# A2b-1 plan review — design seat (API / architecture / security)

**Plan:** `plan-A2b1.md` · **Backend:** `main` @ `ba2b95a2` · **Client:** `main` @ `96b3870` · **Reviewer seat:** `design` (+ `graphql-best-practice`, `springboot-patterns` as criteria) · **Mode:** read-only, no test runs. Locking and SQL are the database reviewer's; where a locking choice has a design consequence it is noted here.

## Summary

The plan is sound. Its spine holds:
- one share lock on the league row, taken before any game lock;
- a scalar pre-read so no `Game` is managed before `findWithLockById`;
- "lock and remember, answer after the role check";
- the gate only on mutation entry points, so exits and the join facade stay open by construction.

I re-derived the mutation list from every `extend type Mutation` block in `G:`. It is complete: 23 league unions plus 4 group unions gain a member, and nothing is wrongly included. Every `path:line` the decisions rest on checks out. The exception is the authorization claim in DS-I1.

Before Task 1 starts:
- one claim about who may report a result is false, and a guard test is built on it, so the test would fail at GREEN (DS-I1);
- the gate decomposition leaves two classes with the same league `requireNotArchived`, and gives A2b-3 no single place to extend (DS-I2);
- the race tests that prove D3 land in Task 7, after the code they pin, so Task 1's checkpoint (the one that introduces the lock order) never sees them RED or GREEN (DS-I3).

No Critical findings.

Spot-checks run (read-only, on `main`):
- `grep -rn "new LeagueArchivedError\|new GroupArchivedError\|new OrganizationArchivedError" src/main | wc -l` → **17** ✓. The plan's after-count is 17 + 24 + 4 = 45. The 24 is 5 result, 3 schedule, 4 season (`createSeason` gains its first catch), 5 team and 7 player catches ✓.
- `.lockArchivedForShare(` → **4** (OwnerJoinGate 2, org 2) ✓. `ownerJoinGate.requireNotArchived(` → **8** ✓. `requireReadableLeagueGame(` callers → **7** ✓.
- `Game.leagueId` writers: only `GameServiceImpl.java:374` on a new entity. `updateGame` (`:400-452`) sets no league field ✓ F1.
- Pre-lock scalar precedent: `GameSeriesRepository.java:40-46` ✓. Its Javadoc gives the same reason D3 gives.
- `LeagueTeamCaptainChangedEvent` has **no listener**, and the only `@EventListener` in `src/main` is `user/listener/UserPreferencesAutoCreationListener.java:27`. So `clearCaptaincy` on an archived league notifies nobody, and no in-transaction listener takes a lock ✓ F12.
- None of the 27 unions is in `SchemaConventionsTest.EXPLICITLY_RESOLVED` (`:99-112`), so class-name resolution covers `LeagueArchivedError` / `GroupArchivedError`. Every affected controller method returns `Object` ✓ F9.

---

## Critical

None.

---

## Important

### DS-I1 — Any league member may report a result, so the "member" row and the Task 1 member guard are wrong
- **Plan:**
  - The who-gets-what table (line 144) says "report / reportWithScore / confirm / dispute — Member (no role): `InsufficientLeagueRoleError` → same".
  - Task 1 `report_member_sameAnswerForArchivedAndActiveLeague() { /* guard: InsufficientLeagueRoleError both */ }` (line 301).
  - Step 2 says "the four guards pass".
  - Review Focus 4 says "the stranger and member parity tests".
- **Evidence:**
  - `cerbos/policies/game_result.yaml:40-50`: `report` is allowed for `league_member`, `league_admin` and `team_captain_for_game`. The comment says "league membership (any participant)".
  - `derived_roles_league.yaml:40-55`: `league_member` = any role on `leagueId`, or an admin of the owning org.
  - `CAPTAIN_OR_ADMIN` (`GameResultServiceImpl.java:74, 140`) is only the `requiredRole` label put on the error. Nothing in the service narrows `report`.
  - `confirm` and `dispute` are captain or admin only (`:51-69`), so the row is right for those two.
- **Why it matters:**
  - On the shared fixture (UNLISTED league, PUBLIC game, no scores), a plain member who reports gets `ScoreNotEnteredError` on the active league today. After Task 1 they get `LeagueArchivedError` on the archived league.
  - So the guard asserts the wrong type on `main` and fails at GREEN. An implementer told it is a guard may "fix" the order instead.
  - The behaviour itself is right and leaks nothing: a member can read the league and its `status`. Only the plan's expectation is wrong.
- **Change:**
  - Table row 1, Member: report / reportWithScore → "success or state error → **`LeagueArchivedError`**"; confirm / dispute → "role error → same".
  - Task 1:
    - replace the member guard with `confirm_member_sameAnswerForArchivedAndActiveLeague` (`InsufficientLeagueRoleError` both);
    - add `report_member_archived_returnsLeagueArchivedError_noResultRow`;
    - add `report_stranger_publicLeague_sameAnswerForArchivedAndActive` (`InsufficientLeagueRoleError` both), the only role-error parity left for report.
  - Task 6: add `archivedLeague_member_reportFalse` (today a member's `reportResult` can be true).
  - Add an F-row citing `game_result.yaml:40-50`, so a reviewer does not "correct" it back.

### DS-I2 — Two gates now share the same league operation; make it one owner-archive gate (rename first, as its own commit)
- **Plan:** D2 "a sibling, `LeagueArchiveGate`"; Task 8 uses `OwnerJoinGate` for group player writes and appends a Javadoc sentence admitting the name no longer fits; Later 7 "Rename `OwnerJoinGate`".
- **Evidence:**
  - `OwnerJoinGate.requireNotArchived(OwnerType.LEAGUE, id)` (`J:league/shared/security/OwnerJoinGate.java:55-68`) and the proposed `LeagueArchiveGate.requireNotArchived(Long)` (D2) have identical semantics: the same repository call, a missing row passes, the same exception. After A2b-1:
    - joins call one of them;
    - league competition writes call the other;
    - group competition writes call the first, under a "join" name.
  - A2b-3 (Later 2) needs "a core SPI taken before `findWithLockById`". Its league-module implementation must answer for league **and group** games (`game.group_id`; the inventory §9 group-game writers). Under the plan it has three candidate homes:
    - `LeagueArchiveGate`, which is league-only;
    - `OwnerJoinGate`, which has no game lookup;
    - a third class.
  - Rename cost: `OwnerJoinGate` appears in 14 files (6 main, 8 test; 33 references). It is a mechanical IDE rename, reviewable as a pure-rename commit.
- **Why it matters:** Two entry points for one decision is how the next writer picks the wrong one, or adds a third. The plan's reason for not renaming (reviewers must read the PR for locking) is met by putting the rename in a separate commit with no behaviour change.
- **Change (recommended):**
  - **Task 0 (cheap):** rename `OwnerJoinGate` → `OwnerArchiveGate` (same package, `league/shared/security`). Rename the field `ownerJoinGate` → `ownerArchiveGate` and `OwnerJoinGateTest` → `OwnerArchiveGateTest`. Update the class Javadoc to "Refuses joins and competition writes on an archived League or Group". No other change. The reviewer checks `git show -M --stat` (all renames or one-identifier edits) and runs the full suite.
  - **Task 1:** add to `OwnerArchiveGate`:
    - `boolean lockArchived(OwnerType, Long)` (non-throwing);
    - `boolean lockArchivedLeagueOfGame(Long gameId)`.

    `requireNotArchived(OwnerType, Long)` stays. The constructor gains `GameRepository`, and `LeagueArchiveGate.java` is not created.
  - **Every call site** uses `ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId())`. Re-derive the Task 9 counts.
  - **Later 2** then says: "A2b-3's core SPI is implemented in `league` by `OwnerArchiveGate`. `findLeagueIdById` becomes a two-column owner projection (`leagueId`, `groupId`), and the gate gains the group branch."
- **If you keep the sibling:** at least drop `LeagueArchiveGate.requireNotArchived`, and have league-scoped writes call `ownerJoinGate.requireNotArchived(LEAGUE, …)`, so each decision has one entry point. Then write the A2b-3 sentence above against `LeagueArchiveGate`, extended to groups. Record in D2 which class A2b-3 extends.

### DS-I3 — D3 is proven only in Task 7, after Tasks 1–6 have landed; move each race row into the task that introduces its lock
- **Plan:**
  - Task 7 is tests only, and "Expected: all pass (guards on the branch)".
  - The Self-review says "T7 needs T1–T3".
  - Task 1's stop gate relies on the existing `GameLockConcurrencyIntegrationTest` only.
- **Evidence:**
  - The Global Constraints require "Write the failing test first and watch it fail".
  - Task 7 Step 2 says the races fail on `main` "at `awaitWaiterOn`", but no task ever runs them RED.
  - Task 1 is the one checkpoint seated `database-reviewer` / most capable that changes the lock order. Its RED/GREEN set has only unit `InOrder` tests. They prove call order on mocks, not where a real transaction blocks or which rows it holds (O-A2b1-4 states this itself).
- **Why it matters:**
  - Task 1's reviewer is asked to approve the deadlock-relevant change without the one test built to catch a deadlock.
  - If Task 7 later finds a wrong wait site, the fix lands after five more tasks have copied the Task 1 shape.
  - Each checkpoint should prove its own claim (user CLAUDE.md: implementer → simplifier → reviewer per task).
- **Change:**
  - Task 1 creates `ArchiveCompetitionRaceIntegrationTest` with these rows, and runs them RED (with the services unchanged) and GREEN:
    - `archiveInFlight_reportWithScore_…`;
    - `archiveInFlight_confirm_waitsOnTheLeagueWithoutHoldingTheGame`;
    - `reportInFlight_archiveWaits_…`;
    - `reportInFlight_reportOnAnotherGameDoesNotWait`.
  - Task 2 adds `archiveInFlight_createScheduledGame_…` and `rescheduleInFlight_archiveWaits_…`. Task 3 adds `archiveInFlight_createSeason_…`.
  - Task 7 is deleted. Its stop-gate list moves into Task 1 Step 3–4.
  - Task 1 is then the largest task. If it gets too large to review in one sitting, split it at the confirm/dispute/void boundary (T1a: gate, finder, report/reportWithScore and their races; T1b: confirm, dispute, void and the confirm race).

---

## Minor

### DS-M1 — The `archiveLeague` doc and PO-A2b1-2 overstate the freeze while core game writes stay open
- **Plan:** The D5 `archiveLeague` doc: "Afterwards its competition is frozen: …". PO-A2b1-2: "Voiding … is refused: it changes final standings".
- **Evidence:**
  - Until A2b-3, the game owner can still `unfinalizeGameResults`. That clears a confirmed result's confirmation through `GameResultFinalizationHook.beforeUnfinalize`, which is a void in effect.
  - Managers can still edit scores on a FINALIZED game, and standings follow (`LeagueGameResultIntegrationTest.ownerEditFlipsWinnerAfterConfirm_…`).
  - The plan's own client-visible table lists these as "Not changed yet".
- **Why it matters:** The SDL doc is the API contract, and "frozen" is false until A2b-3. The PO is told void is refused because it moves standings, while a one-call bypass exists.
- **Change:**
  - Doc: "Afterwards league competition writes (…) return LeagueArchivedError. Game-level edits (scores, update, delete, start/end, finalize/unfinalize, cancel, rosters) are not yet refused."
  - PO-A2b1-2 cost cell: "Until A2b-3 the game owner can still unfinalize, which clears the confirmation."

### DS-M2 — Q1 should name who can see the list, and the PM's open placeholder question it settles
- **Plan:** Q1 (line 180); PO-A2b1-10 (line 176) has empty default and cost cells.
- **Evidence:**
  - `League.players` is "Active LeaguePlayer roster" (`G:league/league-player.graphqls:39-42`), readable by anyone on a PUBLIC league (`league_player.yaml:18-24`).
  - PM §2's privacy case (Alex) is about not being publicly listed.
  - PM §6 leaves open "whether … an admin should be able to remove a placeholder player's name from an archived league for privacy", with the lean "operator path for now".
  - Refusing `removeLeaguePlayer` and `deleteLeaguePlaceholderPlayer` (Task 5) answers both without saying so.
  - "Shrink, never grow" would argue for allowing removal. PM 4's "players can't be changed" argues against.
- **Change:**
  - Rephrase Q1 in user terms: "Once a league is archived, nobody can take a person off its public player list, whether they left or are a placeholder added without their consent. Accept until the operator takedown (PM §6), or allow admins to remove players (never add) on archived leagues?" Keep the recommendation (accept; the operator path).
  - Fill PO-A2b1-10's default ("Accept: Q1") and cost ("Allow: one gate call and one union member fewer on `removeLeaguePlayer` and `deleteLeaguePlaceholderPlayer`").
  - Cite PM §6.

### DS-M3 — Make the fixtures and Later robust to A2b-2 and A2b-3
- **Plan:** The shared fixture's "one scheduled PUBLIC game" (line 235); Later 1–2.
- **Evidence:**
  - A2b-2 will cancel **future** games inside the archive transaction, under the league lock, then take game locks.
  - After that, a fixture game in the future is CANCELLED and **game-locked by the archive holder**. Then:
    - `archiveInFlight_confirm_waitsOnTheLeagueWithoutHoldingTheGame`'s third-transaction `hold()` fails;
    - `forfeitGame_archived_…_gameStaysScheduled` fails.
  - Separately, the archive's own season completion or game cancel will run after `setStatus(ARCHIVED)` + `saveAndFlush` (`LeagueServiceImpl.java:234-237`). A gate on that path re-locks its own row (a no-op for the same transaction) and reads ARCHIVED, so it refuses the archive's own sweep.
- **Change:**
  - The fixture game's `startDate` is a day in the past (still SCHEDULED: report, reschedule and forfeit all accept it). A2b-2's sweep then leaves A2b-1's tests alone.
  - Later 1 adds: "The sweep and the season completion call internal, ungated methods, never `setSeasonStatus` / `cancelGame` entry points."
  - Later 2 adds: "A2b-3 gates core entry points only (R2), so the A2b-2 sweep's internal cancel is not refused."

### DS-M4 — Backlog gaps: group RSVP withdraw on an archived group, and the future `League.viewerCan`
- **Evidence:**
  - `OccurrenceRsvpServiceImpl.withdrawFromOccurrence` (`:204-221`) checks active *membership* (`lockAsActiveMember` `:207`) and `requireWithdrawable` (`:406`, SCHEDULED and not started). It does not check the series is ENDED. On an archived group's materialized games it still promotes waitlisted users and notifies them.
  - `League.viewerIsAdmin` is "Superseded by League.viewerCan once I2 phase 2 ships" (`G:league/league.graphqls:116-121`). Today it is the only signal a client could use to show "Create season / Schedule game", and it stays true on archived leagues.
- **Change:** Later gains two lines:
  - "`withdrawFromOccurrence` on an archived group's games: decide with A2b-2's group-games question";
  - "`League.viewerCan` (I2 phase 2) must be false for writes on ARCHIVED; until then clients gate admin UI on `League.status`."

### DS-M5 — O-A2b1-1: the lock is taken before the read gate, so non-readers can take it too; name a cheaper alternative
- **Plan:** O-A2b1-1; Review Focus 3.
- **Evidence:**
  - `lockArchivedLeagueOfGame` runs before `requireReadableLeagueGame`. So a signed-in stranger who cannot see an invite-only league can share-lock it by guessing a game id.
  - Their answer is unchanged (`GameNotFoundError`). Their latency reveals only "an archive or league edit is in flight right now", which is negligible.
  - Every caller who can be authorized is a league member, an org admin or a captain (`game_result.yaml:40-78`, `league.yaml:52-57`). All three are in the principal's cached attributes (`ATTR_LEAGUE_ROLES`, `ATTR_ORG_ADMIN_IDS`, captain ids).
- **Change:**
  - Accepting is fine for A2b-1; I agree with the default.
  - Add the alternative to O-A2b1-1 and Later: "skip the lock when the cached principal attributes show no role, org-admin or captaincy on the game's league. Such a caller cannot pass authorization, so no answer depends on the status. That cuts the residual to members (A2a's), at the cost of coupling a lock decision to the Cerbos derived roles."
  - Do not do the "authorize twice" alternative: it doubles the Cerbos calls for every authorized caller.

### DS-M6 — Test-spec precision an implementer will trip on
- **RED compiles only with the constructor change.** Every service test builds the service with `new …ServiceImpl(…)` (e.g. `GameResultServiceImplTest.java:147`, `GroupPlayerServiceImplTest.java:62`). "The constructor gains the mock" therefore means the production constructor gains the (unused) parameter in RED. Say so in Tasks 1–5 and 8.
- **`GameRepositoryTest.findLeagueIdById_…` passes in RED** once the finder exists. Call it a guard, or write the test before the finder.
- **Task 6:** `archivedLeague_allFlagsFalse_noCerbosRequestForItsGames() { /* isAllowedMany never, or … */ }`. Make it exact:
  - an all-archived batch → `isAllowedMany` never called (the early return at `:511-513`);
  - the mixed-batch guard → the captured requests contain no resource for the archived game.
- **Race harness duplication.** Task 7 copies about 180 lines of private helpers from `ArchiveJoinRaceIntegrationTest` (`:545-727`). A2b-2 and A2b-3 will want them a third and fourth time. Move them to a package-private `ArchiveRaceSupport` in `T:integration/` in the task that first needs them (Task 1 under DS-I3), and point `ArchiveJoinRaceIntegrationTest` at it. That is the A2a DS-M7 ("say which") applied once.
- **Optional:** in `LeaguePlayerServiceImpl`, `leagueArchiveGate.requireNotArchived(league.getId()); requireNotArchived(team);` reads as two checks of the same thing (F17). Renaming the private method to `requireTeamNotArchived` is a one-line clarity edit inside a method the task already touches.

### DS-M7 — A2b-3 will need a second archived error type; say so now
- **Evidence:** Core cannot construct the `league` DTO `LeagueArchivedError` (`J:league/competition/controller/dto/error/LeagueArchivedError.java`), and core unions have no archived member (inventory §4). A2b-3 therefore needs a core-owned error (for example `GameOwnerArchivedError{ownerType}`). A client will then see two typenames for "this league game is archived", depending on whether the mutation is league or core.
- **Change:** Later 2: "A2b-3 decides the core archived error, and whether league game writes should switch to it or keep `LeagueArchivedError`. The client maps both to the same copy."

---

## Checked, fine

1. **API shape: union list complete.**
   - I enumerated every mutation in `G:league/{game-result,schedule,season,league-team,league-player,league,game-issue,organization}.graphqls`, `G:group/{group,game-series,rsvp}.graphqls` and `G:schema.graphqls`.
   - Competition writes on the league side are exactly the plan's 26, including the batch. `CreateScheduledGameResult` (`schedule.graphqls:143-151`) and `CreateSeasonResult` (`season.graphqls:178-183`) already carry `LeagueArchivedError`. That leaves 23 league unions + 4 group unions (`group.graphqls:349-367`) = 27 ✓.
   - Membership, organization, invite and series/RSVP mutations belong to A1/A2a/A2c, except DS-M4's withdraw. Core `schema.graphqls` mutations are A2b-3.
   - `ReportGameIssueResult` (`game-issue.graphqls:28-31`) stays open ✓. No team-logo upload target exists (`LogoUploadGuard.java:66-68`).
2. **Union modelling and breakage.**
   - Adding a member is how A1/A2a modelled the answer (`UpdateLeagueResult`, `AddLeagueMemberResult`). Placing it after the not-found member matches `CreateScheduledGameResult`.
   - It is additive per `graphql-best-practice` ("no breaking-change anxiety"), and default class-name type resolution covers it.
   - The new `ArchivedFreeze` tests sit beside `writeUnions_carryTheirAggregatesArchivedError` (`SchemaConventionsTest.java:709`). `everyResultUnionHasAnErrorMember` and `archivedErrorDocs_areGeneric` are unaffected.
   - The only behaviour break (success → error on archived owners) reaches no client (item 8).
3. **The error id.** `e.getLeagueId()` / `e.getGroupId()` exist (`LeagueArchivedException`, `GroupArchivedException`). Inputs carry game, season, team or player ids, so echoing the exception's id is right. The caller has passed the role check, as `InsufficientLeagueRoleError.leagueId` already assumes.
4. **Order of answers** (with DS-I1's correction).
   - Game-targeted writes: read gate (`LeagueGameReadGate.java:56-72`) → Cerbos → archived. That gives:
     - stranger on UNLISTED → `GameNotFoundError`;
     - stranger on PUBLIC → role error;
     - member → archived for report, role error for confirm, dispute, void, reschedule and forfeit;
     - captain → archived for report, confirm and dispute;
     - admin and org admin → archived for all.
   - League-scoped writes: role → archived, with admin-only policies (`season.yaml:43-50`, `league_team.yaml:44-51`, `league_player.yaml:43-50`, `group_player.yaml:27-34`).
   - Nobody who cannot read the league learns its status. Readers can already read `League.status`.
   - It matches A1's C2 order and A2a's admin paths. O-A2b1-2's pre-authorization input checks reveal nothing new: strangers get the same answer on archived and active owners.
   - The dispute rate limiter is after the archived answer (`GameResultServiceImpl.java:305`) ✓.
5. **Gate placement versus Hibernate.**
   - Every gate call is before the method's first write. So the native query's auto-flush has nothing to flush, and no managed entity is lock-upgraded (`LeagueRepository.java:57-66`).
   - `autoCompleteSeason` is `@Transactional` and is called through the bean proxy by `SeasonAutoTransitionJob.java:39-41`, so `MANDATORY` holds. `createScheduledGame` runs in its own `REQUIRES_NEW` transaction ✓.
6. **Module boundaries.**
   - `league` already depends on `core :: repository` (`J:league/package-info.java`), and both gates sit inside the single `league` module. Neither `package-info` changes, and `core` gains only a read-only finder.
   - No Cerbos policy reads a status (`grep` over `P:`), so D8 holds.
7. **Exits (scope 4).**
   - `leaveLeague` and `removeMember` (`LeagueMembershipServiceImpl.java:150-186`) write the membership and call `clearCaptaincy` (`:317-336`, direct `saveAll`). They never reach a gated method.
   - Clearing a departed captain on an archived league is right. Captaincy is "who may act" (the `team_captain_for_game` derived role), not history. Leaving it set would keep a departed user's derived role.
   - It is pre-existing on every league, sends no notification (no listener), and PO-A2b1-7 says it in user terms.
8. **Client impact: schema sync only. Confirmed.**
   - `grep` over `W:src`, `W:__tests__` and `W:tests` finds no call to any of the 30 mutations, and no read of `LeagueArchivedError` or `GroupArchivedError`.
   - The six flags are selected (`W:src/lib/graphql-fragments.ts:596-601`), typed (`W:src/lib/types/game.ts:293-298`) and contract-tested by name (`W:__tests__/lib/graphql-fragments.test.ts:44-45`). Only the live reducer passes them through (`W:__tests__/components/game/live/game-live-reducer.test.ts:391-413`); no component reads them.
   - W1's `grep -A12 … | sed '/^$/q'` window fits the prettier-printed unions. The largest after the change, `ConfirmGameResultResult`, is 1 + 9 lines.
9. **Capability flags.**
   - The six are exactly the league `extend type GameViewerCan` fields (`G:league/game-result.graphqls:39-52`), with one producer (`computeLeagueGameCapabilities`, `GameResultServiceImpl.java:479-589`). Filtering archived leagues beside the readability filter (`:503-510`) is the right place: one decision, no Cerbos calls for those games.
   - The core `GameViewerCan` flags (`G:game.graphqls:360-391`) stay truthful in A2b-1, because the core writes they advertise stay open. They belong with A2b-3.
   - No season, team or player capability field exists (`grep viewerCan|canEdit` over `G:`). `viewerIsAdmin` is DS-M4.
10. **`SeasonAutoTransitionJob`.**
    - Skipping is the principled choice for this PR. Completing a season after archive changes an archived league and notifies every member, which is the opposite of PM 4.
    - Deciding under the lock in `autoCompleteSeason` closes the window between the unlocked filter and the write.
    - Q2's user impact also shows on `League.currentSeason`, which returns the newest ACTIVE season (`SeasonController.java:179-197`). Worth one clause in Q2: "the league page keeps showing it as the current season".
11. **`copyTeamsFromPreviousSeason` dry run refused.** The preview is of a write that can no longer be applied, and the gate sits before the source lookup (`LeagueTeamServiceImpl.java:193-212`). That is an engineering ruling and correctly not a PO question.
12. **Task 9 counts.** Recomputed: 14 Java + 7 SDL modified, or 11 + 6 without Task 8, and 18 / 7 / 1 / 12 / 5 gate-call counts. All hold for the plan as written; DS-I2 changes them.

---

## Questions for the controller

1. **DS-I2:** one renamed `OwnerArchiveGate` (Task 0 pure rename), or keep the sibling with the "one entry point per decision" mitigation? Either way, record in D2 which class A2b-3 extends.
2. **DS-I3:** move the race rows into Tasks 1–3, and split Task 1 if it becomes too large?
3. **DS-M5:** accept O-A2b1-1 as written (my default), or adopt the cached-attribute pre-filter now?
4. **DS-M2:** put Q1 to the PO in the reworded form, covering departed members and placeholders together, citing PM §6?
5. **DS-M3:** move the fixture's game to the past now, so A2b-2 does not have to rewrite A2b-1's tests?

## Verdict

**Ready with changes.** Apply DS-I1 (a wrong expectation that fails at GREEN), DS-I2 (a decomposition ruling) and DS-I3 (task order) before Task 1. Fold in the Minors, which are wording, tests and backlog. Nothing here needs a migration, a Cerbos edit or a module-boundary change.
