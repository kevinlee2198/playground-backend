# Adversarial review: plan-B2a-2 (account holders on logged games)

Reviewed against `main` in `/home/kevinlee/workspace/playground/playground-backend-b2a2`, the design (D-L7, §4, §5, §6, §7.1, §9, §10, §12, §15), plan-B0 and plan-B2a-1 deferrals, and the client requirements. Paths are relative to the worktree. "Verified" means I read the code or DDL; "Inferred" means I reasoned about runtime behaviour without running it.

Count: **1 Blocker, 3 Major, 12 Minor.**

---

## Blocker

### 1. A scored singles side (and a scored tennis or pickleball doubles team) cannot be deleted, so the "Former player" remedy and two of the plan's own tests cannot pass

**What is wrong.** The plan's answer to a vacated singles side is "the organizer deletes the Former player side and adds the person" (D10, Review Focus 1, design ruling 10, requirements amendment C1). The score rows under a singles side do not cascade. Deleting the `individual_participant` row cascades to `tennis_individual_metadata` / `pickleball_individual_metadata`. The set and game score rows reference those tables with no `ON DELETE` action, so the delete is rejected.

**Evidence (verified).**
- `V1__initial_schema.sql:868`: `fk_tennis_set_score_individual … REFERENCES tennis_individual_metadata (individual_participant_id)` has no ON DELETE. The same holds for `fk_tennis_set_score_team` (`:869`), `fk_pickleball_game_score_individual` (`:931`) and `fk_pickleball_game_score_team` (`:932`). Volleyball cascades (`:981`).
- `IndividualParticipant` has no JPA association to its metadata (`core/domain/IndividualParticipant.java`). `TennisIndividualMetadata`'s `@OnDelete` (`core/domain/sport/TennisIndividualMetadata.java:32`) affects DDL generation only, and Flyway's V1 is the schema. `deleteIndividualParticipant` calls `individualParticipantRepository.delete(participant)` (`GameParticipantServiceImpl.java:724`), and nothing deletes the set rows first.
- `design-db-review.md:230` already says these FKs make such a delete "fail outright". Design F14 ("set-score rows cascade from individual_participant") is wrong, and the plan inherits the error.

**Inferred.** In 2a, `owner_deletesTheFormerPlayerSide_removesItAndItsScore` (Task 4, logged with `withScore = true`) fails with a foreign-key violation. So does `formerPlayerSide_deletedByTheOwner_thenAnotherAccountAdded_theLeaverRefused` (Task 7). An engineer following Task 4 cannot reach GREEN without a schema change the plan does not list. The same failure hits:
- an organizer deleting a scored tennis or pickleball doubles team (D9's "organizer deleting their own team");
- `deleteGame` on a scored logged tennis or pickleball game, through `Game.individualParticipants` cascade REMOVE.

Each failure is a converted constraint violation, which Hibernate logs at WARN with PostgreSQL's DETAIL (key values). That breaks the plan's own rule that no expected path reaches a constraint (Global Constraints, Privacy). The "Not in this pull request" line that account deletion "deletes their side and score" is also false: that path would fail too.

**Failure scenario.** Dev logs tennis singles with a score, against guest Cy. Dev taps Remove Me, and the side becomes "Former player". Dev, as owner, wants to put themselves back: SIDE_SIZE, as designed. Dev deletes the Former player side: 500, and nothing changes. Dev can never fix the game.

**Smallest fix.** Task 1, D2: in V1, add `ON DELETE CASCADE` to the four constraints above. Add DC12 ("design F14 is wrong; the DB review's pre-existing note is fixed here because B2a-2's remedy depends on it"). Add schema tests `setScore_individualDeleted_rowsGone` and `gameScore_teamDeleted_rowsGone`. Correct the account-deletion line under "Not in this pull request".

---

## Major

### 2. The lock-wait integration tests wait for a SQL fragment that the specified implementation never emits

**What is wrong.** D5's `lockStandaloneGames` locks through `findWithLockByIdInOrderByIdAsc`, even when there is one id. Task 2's and Task 4's tests wait with `awaitWaiterOn(SINGLE_GAME_LOCK)`, where `SINGLE_GAME_LOCK = "id=$1 for no key update"`. The batch query renders `… id in ($1) order by … for no key update`, so the waiter is never matched.

**Evidence (verified).**
- `GameRowLockSemanticsIntegrationTest.java:28` defines the constant.
- `GameRepositoryLockSqlTest.java:56,69`: the single lock ends `for no key update`; the batch lock ends `order by \S+.id for no key update`.
- `GameRowLockGate.awaitWaitersOn` matches the query text by substring (`:162-184`).
- B2a-1's singles path deliberately used `standaloneGameIds().forEach(gameRepository::findWithLockById)` (`GameParticipantServiceImpl.java:593`), which renders the single form.

**Failure scenario.** With a correct implementation, the following fail with "fewer than 1 waiters blocked on 'id=$1 for no key update'":
- `removeUserFromTeamInstance_onAStandaloneGame_waitsOnTheGame_withoutHoldingTheTeam`;
- `deleteIndividualParticipant_…_waitsOnTheGameLock` and `deleteTeamInstance_…_waitsOnTheGameLock`;
- `deleteGame_andAMemberRemoval_…_bothFinish`, which expects two matching waiters and gets one, from `deleteGame`;
- Task 4's `removal_waitsForAStatsSaveInProgress_thenDeletesItsRow`.

The engineer either changes the lock call or the fragment, and the plan says neither.

**Smallest fix.** Pick one and write it into D5 and the tests:
- (a) for the four single-id paths, call `gameRepository.findWithLockById(id)`, as B2a-1 did, and keep `findWithLockByIdInOrderByIdAsc` for the batch paths; or
- (b) add a constant for the batch lock (`"order by g1_0.id for no key update"`, after confirming it in `GameRepositoryLockSqlTest`) and say which test waits on which constant.

### 3. Tags, notifications and `rejoined` are computed from what the request asked for, not from what the write did

**What is wrong.** D15 passes `added` the "new accounts" that Task 6 predicts from the request (D12). D21 calls `rejoined` when "the caller's id is among the requested ids". Neither reads the state after the write. The legacy service does not always do what the request says.

**Evidence (verified).**
- `addUsersToTeamInstance` on a capped team (tennis and pickleball doubles: `TennisFormat.DOUBLES` max 2) runs an all-or-nothing `INSERT … WHERE count + new <= :maxTeamSize` (`TeamInstanceRepository.java:75-88`). When it inserts fewer rows than requested, the service only writes `log.debug` and returns success (`GameParticipantServiceImpl.java:915-927`).
- D12 builds the step-5 sets from requested ids, and step 5 has no team-size rule.

**Failure scenario.**
1. Logged tennis doubles; team A = {owner}. The owner calls `addUsersToTeamInstance(A, {F1, F2})`.
2. Zero rows are inserted, and the mutation answers `AddUsersToTeamInstanceResponse`.
3. `added(g, {F1, F2}, owner)` writes two `game_tag` rows and sends F1 and F2 "Dev added you to a game". Neither is on it.
4. Later the owner adds F1 correctly: F1 is "on no side", so `added` saves `new GameTag(g, F1, owner)`. That is a persist on an existing key: a primary-key violation, a WARN with DETAIL, and the add fails. F1 can never be added to that game.

Finding 4 shows the same gap for `rejoined`.

**Smallest fix.**
- In `UserRosterCommands`, for recorded games and under the step-3 lock, read `before` with D8's two queries before the delegate and `after` after it, then compute `joined = after − before`. Call `added(gameId, joined − caller, caller)` and `rejoined` only if `caller ∈ joined`. Steps 5 and 6 stay predictive; tags, notifications and the record follow the real write.
- Also add to D12 for recorded team games: final roster size > `maxTeamSize` → `InvalidInputException(field, "SIDE_SIZE")`, so the silent no-op is never reached (see also finding 12).
- Test: `addUsers_overTheDoublesCap_sideSize_noTagNoNotification`.

### 4. Two requests for the same team in one roster batch: the final roster is unspecified, and the self-removal refusal can be bypassed

**What is wrong.** `updateGameParticipants` accepts the same `teamInstance.id` twice; there is no validation (`UpdateTeamInstancesInputGraphQLDto.java:9`). The delegate applies the requests in order, so the last roster wins (`GameParticipantServiceImpl.updateTeamInstances` `:486-513`). Admission builds one `TeamAdd` per request (`UserRosterCommands.updateTeamInstances` `:175-180`, while `existingTeams` uses `putIfAbsent`). D12 says only "a roster replacement sets that team to its new set" and does not say which request wins.

**Failure scenario (inferred from the unspecified rule).** P removed themselves from a logged game. Editor E sends `[{id: T1, userIds: [X]}, {id: T1, userIds: [P]}]`.
- If the implementer builds final rosters "first wins": step 6 checks X, the delegate writes {P}, and **P is back on the game without consent**. With finding 3 unfixed, P is also not tagged.
- With "union": the checks pass or refuse correctly, but X is tagged and notified without being on the game.
- Separately, the caller sends `[{T1, [caller]}, {T1, []}]` on a team they are on. D8 writes their self-removal record (they left), then D21 sees the caller among the requested ids and deletes it.

**Smallest fix.** Refuse a batch that names a team id twice: `IllegalArgumentException` is the existing batch idiom, as in `createTeamInstances` (`UserRosterCommands.java:131-133`). Do it in `UserRosterCommands.updateTeamInstances` before authorization, and test it. Finding 3's `joined` set then makes tags and `rejoined` exact.

---

## Minor

### 5. Mixed-parent roster batches can deadlock: admission locks the standalone games before the delegate takes the parent lock and the other game locks

**Evidence (verified).**
- D4 locks "the standalone games among foundTeams" in `UserRosterCommands.updateTeamInstances`.
- The delegate then runs `lockParentsOf(all)` and `findWithLockByIdInOrderByIdAsc(all games)` (`GameParticipantServiceImpl.java:445-449`).
- A score-only batch skips admission and goes straight to the delegate (`UserRosterCommands.java:162-164`).
- `GameWriteGate`'s class Javadoc requires the parent lock before any game row lock (`GameWriteGate.java:33-37`).

**Scenario.**
1. T1 is a roster batch on teams of game 7 (standalone) and game 5 (league). It locks 7, then share-locks league L, then wants 5.
2. T3 is a score-only batch on the same two games. It share-locks L, locks 5, then wants 7.
3. Deadlock: PostgreSQL aborts one of them with 40P01, and the client gets a 500.

It needs a user who is both a league admin and an owner, and a cross-game batch, so it is rare.

**Fix.** In admission's batch path, call `gameWriteGate.lockParentsOf(allGameIds)` and then `findWithLockByIdInOrderByIdAsc(allGameIds)`. That is exactly what the delegate already does (F5), so no new order is introduced. DC5 needs a sentence for the batch case.

### 6. The block check still uses the roster read before the lock, so "plan-B0 K6 closed on standalone games" is not true

**Evidence (verified).** `admitToTeam(team.game(), userIds, team.rosterUserIds(), …)` feeds `addedBySomeoneElse(userIds, roster)`, using the roster read by `teamAccess`/`existingTeams` before any lock (`UserRosterCommands.java:155, 181, 189, 197, 211-218`). D4 asserts the pre-lock rosters are used "only for the authorization targets", and D14 step 4 never says which roster it uses.

**Scenario.**
1. X has blocked owner O, and X is on team T.
2. An editor removes X, and the removal commits between O's `teamAccess` read and O's lock.
3. O's roster replacement for T lists X. X was "already on the team" at the read, so X skips the block check.
4. X is written and, from Task 7, tagged and notified, despite the block (P12).

**Fix.** D14 step 4: the block check's "added by someone else" set is computed from rosters re-read after the step-3 lock: D12's per-team "new" set on recorded games, and a locked re-read on planned standalone games. Change the D4 wording to match.

### 7. Removal paths now take the game row lock before authorization; the plan-B0 deferral on this is neither done nor stated

**Evidence (verified).** plan-B0 "Not in this pull request" (`plan-B0.md:878`): "Removal paths authorizing before their locks: B2a-2 restructures them (D12)". D5 keeps "lock → load → authorize" and widens the lock from a team row (`lockTeamInstanceForRosterAction`) or no lock at all (`deleteIndividualParticipant(s)`, `deleteTeamInstance(s)` load unlocked today) to the **game** row. Any signed-in user can call `removeGameParticipant` with a sequential participant id. They then hold the `FOR NO KEY UPDATE` lock on that game, including a PRIVATE game they cannot read, until Cerbos refuses. While it is held, every roster, score and stats write and `updateGame` on that game waits.

**Fix.** Either authorize removals on scalar rows before locking (as admission does) and re-check after, or record it next to K8 as accepted, with the reason and a test that an unauthorized removal still answers exactly as today. Map the B0 item explicitly in "Deferrals collected".

### 8. "Recorded" is decided from the auth row read before the lock

**Evidence (verified).** `GameAuthScope.of(GameAuthRow)` sets `recorded` from `resultRecordedAt` read before the lock (`GameAuthScope.java:21-29`). Steps 5, 6 and 8 and D21 branch on `scope.recorded()`. That is harmless in B2a-2, because `resultRecordedAt` is written only by `logGame`. But B3's `recordGameResult` "reuses `RecordedGamePlayers`" (plan, "Not in this PR"), and a record racing an add would then skip steps 5, 6 and 8.

**Fix.** After the step-3 lock, take `recorded` from the locked `Game` (`game.isRecorded()`). Note this in D4.

### 9. Doubles sides can exceed two accounts once other accounts are reachable (2b), and the plan does not say so

**Evidence (verified).** `updateTeamInstanceFields` and `createTeamInstanceFromRequest` ignore `maxTeamSize` (design R5; `GameParticipantServiceImpl.java:551-553, 579-584`). B2a-1 accepted R5 while only the caller could be added. In 2b, an organizer can put 3 or more friends on a logged doubles side through a roster replacement, and each is tagged and notified. Requirements §5.1 say "Doubles: up to two people".

**Fix.** Same rule as in finding 3: step 5 refuses a recorded team whose final roster exceeds `maxTeamSize` with `SIDE_SIZE`. Otherwise list it under "Not in this pull request" with the reason.

### 10. Notification spam is not bounded on the legacy add paths

**Evidence.** D15: "A person removed by an organizer and added back later gets a new tag and a new notification." The design's R4 claims tag spam is "bounded by blocking, the per-side cap and the hourly limit". The hourly limit covers `logGame` only, so add → remove → add on the legacy mutations is unlimited.

**Fix.** State it as a risk with its bound, which is the victim blocking or leaving. Or send `ADDED_TO_GAME` at most once per (game, account), keeping a `notified` fact even after the tag is deleted. Either way, D15 should say which, as a departure from R4.

### 11. Moving a player between sides in two calls deletes their stats

**Evidence.** D8 is per transaction. If the W2c edit form, or any client, saves sides one `updateGameParticipant` at a time, the first call makes the player "leave": their stats are deleted, and if the player is the caller a self-removal is recorded. Review Focus 2 covers only a single batch.

**Fix.** Add to "Client follow-up": a move between sides must be one `updateGameParticipants` batch. Add an integration test showing that two separate calls delete stats, so the contract is pinned.

### 12. Two race tests prove less than their names say

- `removal_waitsForAStatsSaveInProgress_thenDeletesItsRow` (Task 4). The stats row is committed before the gate holds `FOR SHARE`, so the test never covers a save that *inserts while the removal waits*. **Fix:** the gate's step inserts the `basketball_stats` row inside the held transaction; then assert the removal deleted it.
- `statsSaveRacingARemoval_endsWithNoStatsForTheRemovedPlayer` (Task 4). The "removal" is a hand-written `DELETE FROM team_instance_members`, so the test exercises only Task 3's share lock and already passes after Task 3. It is a guard in Task 4 and should be labelled as one, or moved to Task 3.

### 13. Task 6 contains a test the interim refusal makes impossible

`updateTeamInstances_swapTwoPlayersBetweenTeams_isNotADuplicate` needs two accounts. On a recorded game in Task 6 at least one of them is "added by someone else", so D14's interim `refuseOtherAccounts` throws `PlayerNotAddableException` after step 5. The test cannot assert delegation until Task 7. **Fix:** assert "no `InvalidInputException`" in Task 6 and add the delegation assertion in Task 7. Or move the test to Task 7.

### 14. Tests that pass before the change are not labelled guards (Global Constraints TDD rule)

These pass on today's code:
- Task 2: `unauthorizedCaller_takesNoGameLock`, `groupGame_takesNoGameLock`, `removeUserFromTeamInstance_groupGame_locksOnlyTheTeam`;
- Task 3: `twoStatsSaves_onOneGame_doNotWaitOnEachOther`;
- Task 4: `leaver_cannotSaveStatsAnymore` (a removed account already fails the participation check), and `statsSaveRacingARemoval…` (finding 12);
- Task 6: `recordedSingles_oneRowAfterADelete_ownerAddsThemselves_isDelegated`, `addUserToTeamInstance_alreadyOnThatTeam_isNotADuplicate`.

`repeatedTagInsert_failsOnTheKey` (Task 7) repeats Task 1's repository test and adds nothing.

### 15. Behaviours with no test

1. `removeUsersFromTeamInstance` and `deleteTeamInstances` (batch) on a recorded game: stats deleted, records written.
2. Q1's two organizer cases (dropping themselves from a roster replacement, deleting their own team): self-removal written.
3. `PlayerLeftGameError` through `updateTeamInstance(s)` and `createTeamInstance(s)`, not only the single add.
4. `logGame` writes one `game_tag` per friend with `tagged_by_id` = the logger.
5. `addedBy` is the editor when an editor adds.
6. An unauthorized removal's answer is unchanged (finding 7).

### 16. "Former player" shows every viewer that someone took themselves off; the PR text should say so

In singles, an organizer's removal deletes the side, while a self-removal leaves "Former player". Every viewer of the game (link viewers, followers who saw it in the person's history before) can therefore tell a self-removal from a correction. Requirement T4 and design ruling 10 chose this, but P14 ("No one else learns of a removal") and D13 read more strongly.

**Fix.** One line in B2a-2a's "Behaviour changes" and PR description stating this residual. Nothing else in leaving reveals the act to non-managers (see the checked list below).

---

## Checked and found sound

- **2a stays closed to other accounts.** `refuseOtherAccounts` stays in `UserRosterCommands`, and `ACCOUNTS_NOT_SUPPORTED` stays in `logGame`. Invitation accept, join links, RSVP, the league scheduler and group materialization never add to a logged game: the only service add callers are `UserRosterCommands`, `GameFromSeriesServiceImpl`, `OccurrenceRsvpServiceImpl` and `LeagueScheduleServiceImpl`, and the last three are group or league games only.
- **2b commit order.** Task 7 lifts the refusal in the same commit as tags and notifications, after Task 6's refusal of people who left. Task 8 opens `logGame` together with its own block check.
- **Authorization first.** Steps 5 and 6 are reachable only by managers on recorded games: Cerbos team `update`/`add_user` and individual `create` for other accounts are owner or editor only, and the self rules carry `game_recorded == false` (`team_instance.yaml`, `individual_participant.yaml`).
- **Vacated rows and Cerbos.** The user self `update`/`delete` rules deny a row with no `participant_user_id` (attribute omitted, `ResourceAttributeEnrichers.java:196-198`). Owner and editor `delete` are unconditional.
- **Stats.** Ten tables, each `UNIQUE (user_id, game_id)` and referenced by no other table. Each service is pinned to one `SportType`, so SOFTBALL and SWIM have no stats.
- **Stats saves never write the game row.** No `Game` setter or `GameRepository` use in `statistic`, and `Game` has `@DynamicUpdate` with no lifecycle callbacks. So the share lock cannot be upgraded into a deadlock between two concurrent saves.
- **Lock order with guests.** `addGuestToTeamInstance` (team lock, no game lock) cannot deadlock against D5's game → team order, because it never waits on the game row.
- **`deleteGame` and RSVP paths.** `deleteGame` takes parent → game; the RSVP paths run on group games, where `standaloneGameIds()` is empty.
- **Existing helpers.** `GameRowLockGate` has `holding`, `awaitWaitersOn(fragment, n)` and `withoutWaiting`.
- **No stale `Game` before the admission lock.** The admission reads are scalar projections, and the ownership resolver leaves only a lazy proxy, so D4's lock loads a current `Game`.
- **Notifications.** The type resolver switch, the template stored as TEXT (no CHECK on `notification.template`) and the after-commit `@ApplicationModuleListener` pattern match D18. Error unions resolve by class name, so `PlayerLeftGameError` needs no `GraphQLConfig` case.
- **Schema diff.** It matches today's SDL lines (`game.graphqls:255, 1045, 1200-1215`), and the error unions are as stated.
- **Design corrections.** DC1 (no input can name an existing guest before B2b/B2c), DC2, DC3, DC4, DC6, DC7 and DC9 are sound, and their losses are stated. The design's `AddGuestToTeamInstanceResult` member is dropped with a reason.
- **Leaving reveals nothing else.** `PlayerLeftGameError` and `selfRemovedUsers` reach managers only. Team-game removals look the same whether self or organizer. No notification or event distinguishes them except the singles side (finding 16).
- **Deferrals.** plan-B2a-1's deferrals (concurrent self-adds, DC8 unions, D10 interim, R5 noted, third team side and guest cap passed to B2c) are all collected. plan-B0's are too, except the item in finding 7.

---

## Re-check of the revision

I re-checked the revised `plan-B2a-2.md` against the code, scoped to what changed. I read the changed tasks themselves, not only the "Review response" table:
- the split (header, D1);
- DC12–DC14;
- D4, D5, D8, D12, D15, D21–D25;
- Tasks 1–3, 7, 9 and 10;
- Global Constraints, "Not in this pull request", Risks and the schema diff;
- `plan-B2a-2-db-review.md`.

Count: **15 of the 16 earlier findings are fixed and 1 is partly fixed. New: 0 Blocker, 1 Major, 2 Minor.**

### Status of findings 1–16

| # | Status | Where it is fixed (checked in the task text) |
|---|---|---|
| 1 | Fixed (depends on the other PR) | DC12 and F24. Task 1 Step 0 stops if V1 lacks the cascades. The fix exists on `fix/scored-side-delete-fails` (worktree `playground-backend-scorefk`): V1 lines 868, 869, 931 and 932 carry `ON DELETE CASCADE`, and Step 0's grep prints 4 against them. The metadata tables already cascade from the side (`V1:840, 852, 904, 916`). |
| 2 | Fixed | D5's one-id rule. `GameLockSql` constants are pinned by `GameRepositoryLockSqlTest`. Every waiter names the constant its path emits: T2 and T7 removals and T10 admission use `SINGLE_GAME`, T3 uses `GAMES_SHARE_IN_ID_ORDER`. `deleteGame` plus a removal is two `SINGLE_GAME` waiters. |
| 3 | Fixed | D25, with D15 and D21 fed `joined`. Tests: T7 `…callerRequestedButNotWritten…`, T10 `recordedGame_requestedButNotWritten_notAdded` and `ownerReAddsAFriendAlreadyOnThatTeam_…`, with the required mutation. |
| 4 | Fixed | D24 and T9 tests. |
| 5 | Fixed | D4 roster batch (parents, then every game in id order) and T2 `updateTeamInstances_locksParentsThenAllGamesInIdOrder`. |
| 6 | Partly | Fixed on standalone games (D4 re-read under the lock, with test and mutation). The reason D4 gives for leaving league and group games open does not hold for the paths where the hole exists: see 18. |
| 7 | Fixed | D23 and Task 1, with the required mutation and the `withoutWaiting` probe. |
| 8 | Fixed | D4 "Recorded is read from the locked game"; T2 `recordedBranch_readsIsRecordedFromTheLockedGame`. |
| 9 | Fixed | DC14 and D12's doubles cap, which counts guests; T9 tests and mutation. The third team side is collected under "Not in this PR" (B2c). |
| 10 | Fixed | DC13, D22 (`game_add_notice`) and T10 tests and mutation. See 19 for the product side. |
| 11 | Fixed | Behaviour changes 2b, Client follow-up, T7 `ownerMovesThemselvesInTwoCalls_…`. |
| 12 | Fixed | T7's gate now inserts inside the held `FOR SHARE` transaction. T3 `statsSave_afterAConcurrentRosterRemovalCommits_isRefused_noRow` is a real RED: without the share lock, `awaitWaiterOn(GAMES_SHARE_IN_ID_ORDER)` never matches. |
| 13 | Fixed | T9 guards, then T10 `…_isDelegated`. |
| 14 | Fixed | Guards are labelled in T1, T2, T3, T7, T9 and T10. |
| 15 | Fixed | All six items have named tests (T1, T7, T9, T10, T11). |
| 16 | Fixed | Behaviour changes 2b and the Task 8 PR text. |

### Attacks on the new parts that found nothing (verified)

- **The split.** After 2a and after 2b, the interim `refuseOtherAccounts` and `ACCOUNTS_NOT_SUPPORTED` remain, and Tasks 4 and 8 grep for both. The interim refusal now reads the locked roster and the locked `isRecorded()`, which is stricter than before. In 2b, `rejoined` is reachable only by a manager adding themselves.
  - The only account writers are still `UserRosterCommands`, `logGame` and three group or league callers (`GameFromSeriesServiceImpl:157`, `OccurrenceRsvpServiceImpl:433`, `LeagueScheduleServiceImpl:376`). No update path writes `IndividualParticipant.userId`.
  - In 2c, Task 9 keeps the interim refusal. Task 10 lifts it in the same commit as tags and notices, after steps 5 and 6 and D24. Task 11 opens `logGame` together with its own block and existence checks. No commit lets another account in before every protection is active.
- **D23.** Every removal path re-runs Cerbos on locked state: `lockTeamInstanceForRosterAction:1007`, `deleteIndividualParticipant:714`, `deleteIndividualParticipants:747`, `deleteTeamInstance:794`, `deleteTeamInstances:825`.
  - If the first check allows and the second denies, the caller gets today's FORBIDDEN.
  - If the first check denies a caller whom a later state would allow, the request is refused: a stricter snapshot, with no write and no leak.
  - Missing ids, unreadable games and denials give today's answers, so there is no new existence oracle.
  - The pre-check loads no `Game` entity. Ownership leaves only a lazy proxy (`GameMember.game` is LAZY), so the later lock still loads current state.
  - RSVP withdraw passes the same principal, so the extra Cerbos call answers the same way.
- **D25 and league or group games.** `before` and `after` run only on recorded games, and `game_recorded_standalone` (`V1:1679-1680`) makes every recorded game standalone. So admission always holds the game lock there, and `before` (just before the delegate) and `after` (after the flush) are read under it.
- **D24 and the block check.** Verified: `admitToTeams` (`UserRosterCommands.java:211-218`) checks blocks over the union of every `TeamAdd`, one per request (`:174-181`). The delegate replaces the roster per request in order (`updateTeamInstanceFields`, `GameParticipantServiceImpl.java:576-585`), so the final roster is a subset of that union. There is no bypass today, so the planner's conclusion holds.
- **`game_add_notice`.**
  - It cannot be bypassed: every recorded-game add goes through `UserRosterCommands` under the game lock, or through `logGame` on a game nobody else can see yet.
  - A deleted and re-logged game has a new id, so its first notice is sent.
  - The rows cascade when the game or the account is deleted.
  - The event goes through the Modulith JPA publication registry (`spring-modulith-starter-jpa`, `build.gradle.kts:40`), so a notice row committed without its notification can be resubmitted.
- **Global batch lock order.** Every multi-game locker takes parents first and then games in ascending id order:
  - `updateTeamInstances:445-448`;
  - `updateIndividualParticipants:638-641`;
  - stats (D6);
  - `cancelForOwnerArchive:232`, inside the archive's parent lock;
  - league result paths (`GameResultServiceImpl:137-138`, league before game);
  - `deleteGame`.
  - The delete batches (D5) lock only the standalone subset, in the same order, and never wait on a group or league game row.
  - RSVP takes series, then rsvp, then the parent share lock, then the team row, and never the game row on group games.
  - I found no path that takes these locks in a different order.

---

### 17. (Major) An explicit `userIds: null` empties a team on a logged game without the leave branch, if D8's "with user ids" gate is read the way `UserRosterCommands` reads it

**What is wrong.** D8 (plan line 406) skips the before/after reads "for an `updateTeamInstance` without user ids, and in `updateTeamInstances` for a game where no request carries user ids". The code has three states for `userIds`, and two different tests for "has user ids":
- `UserRosterCommands` tests `getUserIds().isPresent()` (`:146, :162, :177`).
- The write uses `callIfNotOmitted(request.getUserIds(), …, Set.of())` (`GameParticipantServiceImpl.java:579-584`). An explicit `null` (`ArgumentValue.isEmpty()`) clears the roster to an empty set (`ArgumentValueUtil.java:29-30`).
- `kindsOf` counts it as a roster write (`!isOmitted()`, `:567`).

The SDL allows the null: `UpdateTeamInstanceInput.userIds: [ID!]` (`game.graphqls:613`). The converter passes the `ArgumentValue` through unchanged (`UpdateTeamInstanceInputGraphQLDtoToUpdateTeamInstanceSaveRequest.java:16`). No Task 7 test covers the explicit null; `updateTeamInstance_scoreOnly_onARecordedGame_readsNothing` covers only omission.

**Evidence.** Everything above is verified. That an implementer will write the gate as `isPresent()` is inferred, from the plan's wording and the idiom in `UserRosterCommands`.

**Failure scenario.**
- In 2c, the owner adds friend X to team A of a logged basketball game. X gets a tag and saves stats.
- The owner sends `updateGameParticipant({id: A, userIds: null})`. The roster is cleared, D8 is skipped, and X's stats and tag stay on a game X is no longer on.
- The owner adds X back. D12 sees X as new and the delegate writes X. Then `added` persists `GameTag(g, X)` on an existing key.
- The result is `game_tag_pkey` 23505: the mutation fails with INTERNAL_ERROR, and Hibernate logs WARN with `DETAIL: Key (game_id, user_id)=(…)`. That log line carries ids read from data, which the standing rule forbids, and the Global Constraints say this cannot happen. X can never be added to that game again.
- The same request with the owner on the team writes no self-removal record (D9).
- In 2b the stats and tag deletions are skipped in the same way.

**Smallest fix.**
- D8: gate on "a request whose `userIds` is not omitted (explicit null included)", the delegate's own `!isOmitted()`, in both the single and the batch form.
- Task 7: add `updateTeamInstance_userIdsExplicitNull_onARecordedGame_everyoneLeaves` (unit: `left` is called with the whole roster) and one integration case (stats rows 0, tag rows 0).
- Required mutation: gate on `isPresent()` → that test fails.

### 18. (Minor) The league and group block-check gap can be closed without the RSVP inversion D4 gives as its reason

**What is wrong.** D4 "What stays open" keeps the pre-lock roster on league and group games, because "locking the game in admission on group games would invert the RSVP order". That gap exists only where a roster is involved: `addUser(s)ToTeamInstance` and `updateTeamInstance(s)`. Creates and individual adds use an empty roster. On those paths the delegate already takes a lock sequence that admission could take earlier, as D4 already does for the batch:
- `updateTeamInstance` locks the game on **every** game, league and group included: parents, then `findWithLockById` (`GameParticipantServiceImpl.java:391-394`).
- `addUser(s)ToTeamInstance` take parents, then the team row (`lockTeamInstanceForRosterAction:996-998`). RSVP's team path takes the same parent-then-team order (`OccurrenceRsvpServiceImpl:455`).
- Taking that sequence in admission and re-reading the roster from the locked team row adds no lock and no new order.
- For the batch, removals on group teams take only the team row, so the game lock admission already holds does not close the gap. Locking the target team rows after the game locks follows the global order (game → team_instance).

**Evidence.** The delegate lock calls are verified. That no inversion results is inferred from those orders.

**Failure scenario.** As in finding 6, on a league or group game: X, who has blocked the organizer, is removed and re-listed within the same few milliseconds, and the re-listing skips the block check. The owner's rule is that a protection is never deferred without a reason that holds.

**Smallest fix.** In D4, for league and group targets:
- single `updateTeamInstance`: parents → `findWithLockById`;
- `addUser(s)ToTeamInstance`: parents → `findWithLockAndRosterById`;
- the batch: after the game locks, team rows in id order.

Then re-read the target rosters from those locks. Move the "Not in this PR" line into D4, with one test per form.

### 19. (Minor) "Once per game, ever" narrows requirement C3, but the owner is not asked

**What is wrong.** Requirements C3 (`W:…/requirements.md:353`) says "Adding an account holder while editing sends them the 'added you' notification." D22 sends nothing on a re-add after an organizer removal, permanently. The plan records the departure from design R4 (DC13), but neither "Questions for the owner" nor the 2c PR text marks it as a change to a requirement line.

**Evidence.** The requirement line and D22 are verified. That the owner might want a bound other than "once ever" (for example, notify again after a gap) is inferred.

**Failure scenario.** An organizer removes a friend by mistake and adds them back a day later. The friend gets no notice and finds the game only by chance.

**Smallest fix.** Add Q3 to "Questions for the owner": recommend once per game, and the cost of "no" is about one `created_date` comparison in `added`. List C3 under the 2c behaviour changes.

### Verdict on the revision

The revision closes the earlier Blocker and Majors. Its new parts hold up: the split, D23, D25, the notice table and the lock order. **Ready to execute once 17 is folded into D8 and Task 7** (one sentence, one test, one mutation). 18 and 19 are small plan edits that can go in before Task 2 and Task 10 are dispatched.
