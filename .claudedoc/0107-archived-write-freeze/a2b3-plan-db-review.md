# A2b-3 plan — database review (persistence, locking, concurrency)

Reviewer seat: `database-reviewer` (PostgreSQL 18, Hibernate 7, Spring `@Transactional`, READ COMMITTED, `lock_timeout` 10 s via Hikari `connection-init-sql`). Skills loaded: `postgres-patterns`, `jpa-patterns`.
Plan: `plan-A2b3.md` (1,063 lines, read in full). Brief: `.superpowers/sdd/plan-A2b3/planner-brief.md` (R1–R10). Prior rules: `plan-A2b1.md`, `plan-A2b2.md` and their database reviews. Code: worktree `playground-backend-a2b3` at `main` `6a258024`.
I re-read the code behind every lock and query the plan relies on, and I ran my own grep for internal callers of gated methods instead of using F8's list. Nothing was run: no Gradle, no tests, no database, no `EXPLAIN`.

## Summary

The league half is sound. Every gated core write can take its owner's share lock as its first lock. No core path takes an owner row after a game, team-instance or series row. Owner columns never change after insert. I checked each gated shape (A–E) against `archiveLeague` and `archiveGroup` as merged, including implicit FK `KEY SHARE` locks and third rows (team instance, game result, invitations, seasons, series), and found no inverted pair. Batches across owners cannot deadlock: an archive holds exactly one owner row, and an archive that is waiting for its UPDATE holds nothing. The viewer-flag read is batched and goes by primary key. No migration is needed.

The group half (Task 8) is not sound as written:

- **DB-C1.** A third group path holds series locks and then calls gated core methods: a member leaving, or being removed (`dropRsvpsForDepartedMember`). The plan does not list it and does not reorder it. Once the group half is on, it deadlocks against `archiveGroup`. This is the inversion D9 exists to prevent.
- **DB-I1.** The proof Task 8 gives that the reorder matters is mis-stated. Its mutation check (a) cannot deadlock in a two-party, holder-first row. No row exercises the interleaving that actually deadlocks.

The Minor items are: a lock-timeout row that copies the old tester mistake, a coverage check that is weaker than A2b-1's, a cross-owner race row whose id order is left to chance, an A2b-2 pin that is lost without need, and corrections to the text of O-A2b3-1 and D3.

## Critical

### DB-C1 — Group departure holds every ACTIVE series lock and then calls gated core methods; with Task 8's group half on, it deadlocks against `archiveGroup`

- **Plan:** D1 (no row), D3 shapes F–H, D7 (X4–X5 only), D9 "What lands together" (materialize and withdraw only), O-A2b3-3 ("Today that is only materialize and withdraw"), F8, Review Focus 3 and 6.
- **Evidence:**
  - Both departure paths call the cleanup with no group lock held. `GroupMembershipServiceImpl.removeGroupMember` (`:131-146`) and `leaveGroup` (`:150-165`) read the group unlocked (`requireGroup`, `:232-234`), check Cerbos, save the membership, then call `occurrenceRsvpService.dropRsvpsForDepartedMember` (`:141`, `:160`). `requireNotSoleAdmin` (`:242-246`) is a plain count.
  - `OccurrenceRsvpServiceImpl.dropRsvpsForDepartedMember` (`:260-307`) first locks every ACTIVE series of the group in id order: `findByGroupIdAndStatusOrderByIdAsc` (`:261-262`), which is `@Lock(PESSIMISTIC_WRITE)` (`GameSeriesRepository.java:24-29`).
  - For each frozen YES/WAITLIST row on a future SCHEDULED game, it locks that date's RSVP rows (`:302`) and calls the private `withdraw` (`:305`). `withdraw` calls the gated `deleteIndividualParticipant` (`:431`, `:433`, P14), `createIndividualParticipant` (`:461`, P2) and `removeUserFromTeamInstance` (`:482`, P12).
  - `archiveGroup` locks in this order: the group (`saveAndFlush`, `GroupServiceImpl.java:208`), then the same series, ordered and locked (`:215-216`).
- **The cycle (Task 8 as written):**
  1. A departure locks series S1…Sn.
  2. `archiveGroup` updates the group row. The departure holds no lock on it, so this succeeds. The archive then waits on S1.
  3. The departure reaches `withdraw`. P14's gate asks for the group's `for share` and waits on the archive.
  4. PostgreSQL aborts one of the two with `40P01`. The member's leave, or the admin's archive, fails with a top-level `INTERNAL_ERROR`.

  The window runs from the departure's series lock to its first gated call. That is milliseconds, but the case is ordinary: a member leaves while signed up for next week's game.

  The other order is safe. The archive commits first, the departure's locked select then re-reads the series as ENDED, and they no longer match. With Tasks 1–7 only, the group half takes no lock, so nothing inverts. That is why only Task 8 is affected.
- **Why it matters.** D3 claims every pair is uninverted, and D9 claims Task 8's commit is complete. Neither holds. Task 8's stop gate ("any `40P01` anywhere stops the task") would not fire, because no row drives a departure.
- **Change (smallest):**
  1. In Task 8, add a third reorder that lands in the same commit as the group half. The first statement of `dropRsvpsForDepartedMember` becomes `ownerArchiveGate.lockArchived(OwnerType.GROUP, groupId);`, before `findByGroupIdAndStatusOrderByIdAsc`. It locks and does not refuse, because leaving stays open on an archived group (A2b-1 R2), and on an archived group the method returns early anyway since no series is ACTIVE. `OccurrenceRsvpServiceImpl` already sits in the league module, beside `OwnerArchiveGate`.
  2. Add the path to D1 (row X7: `leaveGroup` / `removeGroupMember` → `dropRsvpsForDepartedMember` → P14 / P12 / P2, internal, "group S before the series locks [T8]"). Also add it to D7's table, to D3's lock table (shape I: group S → every ACTIVE series in id order → RSVP rows → P14 / P12 / P2, where the gate re-locks the group with no wait), to D9 item 2, to F8, and to O-A2b3-3.
  3. Tests:
     - Unit: `dropRsvpsForDepartedMember_locksTheGroupBeforeTheSeries` (InOrder: `lockArchived(GROUP, gid)` → `findByGroupIdAndStatusOrderByIdAsc`).
     - Race rows, both orders:
       - `leaveGroupInFlight_withAFrozenYes_archiveGroupWaitsOnTheGroup_thenCancelsTheGame`. The holder is `groupMembershipService.leaveGroup` for a member with a YES on a future materialized INDIVIDUAL game. The wait site is `GROUP_UPDATE`. Assert the member is off the roster and the game is CANCELLED.
       - `archiveGroupInFlight_leaveGroup_waitsOnTheGroupWithoutHoldingTheSeries`. The wait site is `GROUP_SHARE_LOCK`. The probe is `assertSeriesRowFree`. The leave then succeeds.
     - Guard: `leaveGroup_archivedGroup_stillSucceeds`.
  4. Mutation check: drop the new lock. The archive-in-flight row fails at `awaitWaiterOn(GROUP_SHARE_LOCK)`, because the departure blocks at the series select. DB-I1's three-party row turns that same mutation into a deterministic `40P01`.

## Important

### DB-I1 — Task 8's "the order that matters" check cannot deadlock as described; no row exercises the cycle the reorder prevents

- **Plan:** Task 8 Step 5 (a) ("`materializeInFlight_…` deadlocks (`40P01`) or times out"); Review Focus 6 ("the mutation check in Task 8 … is the proof the order matters"); D3 "Cost if wrong" (Task 8's group rows are the stop gates). The same mistake appears in Task 2 Step 5 (a)'s aside: "With an upcoming game, the archive and the start deadlock."
- **Evidence:**
  - `waiterBehind` / `waiterBehindThenProbe` run the holder's step to completion inside a transaction they keep open. Only then do they start the waiter (`ArchiveRaceSupport.java:85-104`).
  - With the mutation, materialize goes series first (`lockAsMember`, `GameFromSeriesServiceImpl.java:107`). The holder takes the series, inserts the game, takes the group `for share` inside P2's gate, and finishes. The archive then waits at `GROUP_UPDATE`, exactly as with the reorder. The row passes.
  - The cycle needs the materializer to be waiting for the group while holding the series. In a two-party row that holder never waits.
  - Task 2's aside fails the same way. The archive holder has already finished and holds the upcoming game. The mutated `startGame` just queues on the single-row game lock. That is a wait, not a cycle.
- **What does catch mutation (a):** `archiveGroupInFlight_materialize_waitsOnTheGroupWithoutHoldingTheSeries_…`. Its waiter blocks at the series select, not at `GROUP_SHARE_LOCK`, and its answer is `GameSeriesEndedError`. That is enough to prove the invariant (the waiter holds no series while it waits for the group), but it is not the deadlock the stop gate looks for.
- **Change (smallest):**
  1. Restate Task 8 Step 5 (a): "`materializeInFlight_…` still passes. `archiveGroupInFlight_materialize_…` fails at `awaitWaiterOn(GROUP_SHARE_LOCK)`, and its probe or answer fails too." Correct Task 2 Step 5 (a) the same way: the mutated start waits on the game behind the archive, and it does not deadlock.
  2. Optional, but it is the only real pin of the cycle: add a three-party row for materialize, and the same shape for departure (DB-C1). It should use deterministic queue order:
     1. A raw holder takes `select id from casual_group where id = ? for no key update` through `GameRowLockGate.holding`.
     2. Submit `archiveGroup` and await `GROUP_UPDATE`. The archive is now first in the tuple-lock queue.
     3. Submit the materialize and await `GROUP_SHARE_LOCK`.
     4. Probe `assertSeriesRowFree`, then release.

     With the reorder, the archive gets the group, ends the series and commits. The materializer then reads the group as ARCHIVED and answers `GroupArchivedError`. With mutation (a), the materializer is blocked inside P2 while holding the series. The probe fails, and without the probe the release produces `40P01`. I expect the archive to win the queue because it queued first. The first run should record that.

## Minor

### DB-M1 — The lock-timeout row repeats A2b-2's tester mistake and asserts null on a non-null field

- **Plan:** Task 2 `archiveHeldPastLockTimeout_startGame_topLevelError_nothingChanged` ("`admin.tester().mutate().responseTimeout(Duration.ofSeconds(20)).build()`", "`startGame` null").
- **Evidence:**
  - The harness Javadoc says both timeouts must be raised, because the WebTestClient under the tester also stops at 5 s (`ArchiveRaceSupport.java:25-28`). The existing timeout row does that: `.webTestClient(client -> client.responseTimeout(Duration.ofSeconds(20))).responseTimeout(Duration.ofSeconds(20))` (`ArchiveCompetitionRaceIntegrationTest.java:669-675`).
  - `startGame` returns `StartGameResult!` (`src/main/resources/graphql/schema.graphqls:395`), so a top-level error removes the field (`pathDoesNotExist`, as at `:693-698`). The field is never null.
- **Change:** copy the existing pattern, with both timeouts and `.path("startGame").pathDoesNotExist()`. As written, the row fails loudly at about 5 s with a client timeout, not silently.

### DB-M2 — `requireCovers` checks that the game was covered, not that the locked owner is the game's owner; make it compare, as A2b-1 does

- **Plan:** D2 `GameOwnerLock.requireCovers(Long gameId)`, "It fires only for a game inserted between the pre-read and the load (owner columns are written only at insert, F11)". Later 13.
- **Evidence:** A2b-1's `GameLeagueLock.requireLockedFor(Game)` compares the loaded game's `leagueId` with the locked one (`OwnerArchiveGate.java:107-120`). A2b-1 adopted DB-M1 so that its D3 would not rest only on owner columns being immutable. Every gated method loads the game (or the team instance or participant with its game) before `requireCovers`, so the owner ids are free to compare.
- **Change:**
  - `GameOwnerLock` keeps `Map<Long, GameOwnerRow>` from the pre-read.
  - `requireCovers(Game game)` throws `IllegalStateException` unless the pre-read holds the game and its `leagueId` and `groupId` equal the loaded entity's.
  - Callers pass the entity (`teamInstance.getGame()` and so on).
  - The cost is the same, and a future "move a game" feature then fails closed instead of locking the wrong owner. Owner immutability holds today; see "Checked" 4.

### DB-M3 — The cross-owner batch row only tests two owners if the archived league has the higher id; state it and assert it

- **Plan:** Task 4 `archiveInFlight_batchScoreEditAcrossTwoLeagues_waitsOnTheArchivedOne_holdingNoGame` ("games a (league A, active) and b (league B, being archived)"), Review Focus 2.
- **Evidence:** owners are locked in ascending id order (D2). If B < A, the batch waits on B first while holding nothing, and the row is just the single-league row again. It holds A's share lock while blocked only when A < B.
- **Change:** say that league B is `secondLeague()`, so it is created later and has the higher id. Add `assertThat(b.leagueId()).isGreaterThan(a.leagueId())` before the race.

### DB-M4 — Keep A2b-2's "the sweep decides from the locked rows" race pin with a raw-update holder instead of dropping it

- **Plan:** D10 "A2b-2's two rows change meaning": "A2b-2 Task 3b's mutation (b) (a stale entity loaded before core's lock) loses its race pin. Its unit pin `neverLoadsAGameBeforeTheLock` stays."
- **Evidence:** the rewritten `startGame` row now waits at `LEAGUE_UPDATE`, so the archive's id query runs after the start commits and never sees a row that changes under its lock. A raw holder recreates that case without any production writer.
- **Change:** add `archive_upcomingGameStartedByARawHolder_waitsOnIt_thenSkipsIt` to Task 2.
  - The holder is `GameRowLockGate.holding(tm, jdbc, label, () -> jdbc.update("update game set game_status = 'IN_PROGRESS' where id = ?", gameId))`.
  - The archive waits at `GAMES_IN_ID_ORDER_LOCK`. After release, the locked select re-reads the row at its new version (EvalPlanQual), and the archive answers `cancelled 0` while the game stays IN_PROGRESS.
  - A2b-2 Task 3b's mutation (b) bites again.

### DB-M5 — O-A2b3-1 understates a batch: one request can share-lock up to 20 owners before authorization

- **Plan:** O-A2b3-1, D3 "The exposure that remains" ("any signed-in caller who names a game id holds its owner's share lock").
- **Evidence:**
  - `updateTeamInstances` locks every owner of every named team instance's game, and only then runs `assertBatchPermitted`. The input is capped at 20 items (`UpdateTeamInstancesInputGraphQLDto.java:9`, `@Size(max = 20)`).
  - The stats bulk inputs name one game each (`Save*StatsBulkInputGraphQLDto`, `gameId` plus at most 50 rows), so they lock one owner.
  - The individual batches (P8, P16) take sets of participant ids. I did not find a cap on them.
- **Change:**
  - Reword O-A2b3-1: "… holds the share lock of every owner of every game named in the request (at most 20 for team-instance batches) until authorization fails."
  - In Task 4 or Task 5, check whether `updateGameParticipants` (individuals) and `removeGameParticipants` have an input cap, and record it.
  - Accepting the residual stays right. The hold is one Cerbos batch.

### DB-M6 — D3 text corrections

- **Plan:** D3 lock table, "A consequence for A2b-2's sweep", "Two owners in one batch", "Per gated write".
- **Changes:**
  1. **The A2b-2 consequence** ("no production writer holds one of that owner's games") holds for leagues from Task 1 on. For groups it holds only with Task 8 and DB-C1's departure lock. Until then `archiveGroup`'s game step still waits on core writers of group games, so A2b-2's "k × 10 s" bound stays live for groups. Say so.
  2. **Series locks.** `findByIdForUpdate` and `findByGroupIdAndStatusOrderByIdAsc` are `PESSIMISTIC_WRITE` (`GameSeriesRepository.java:28, 36`). Like games, that renders `for no key update` (`GameRepository.java:24-27`), not `FOR UPDATE`. Nothing changes, but the table should say what the database does.
  3. **Shape D's FK checks** take `KEY SHARE` on `game` and on the other parents of the row: `playground_user`, `team_instance`, `game_result` for audits. No archive locks any of them in a mode that conflicts.
  4. **The ascending owner order** is not what makes multi-owner batches safe. No writer takes two owner rows exclusively. An archive waiting on its UPDATE holds nothing. PostgreSQL also lets a new `FOR SHARE` pass a queued updater while only share lockers hold the row (A2a D4 interleaving 4). The order does make it safe even if share lockers had to queue FIFO. Keep it, and give that as the reason. This answers Review Focus 2.
  5. **"Two extra statements" per gated write** is three for writes addressed by team instance or participant id (P5–P17): the id → game read, the owner pre-read, and the `for share`. It is still all primary-key reads.

## Checked and found sound

1. **Owner-row lock modes.**
   - The gate's lock is the existing native scalar `select status = 'ARCHIVED' … for share` with `MANDATORY` (`LeagueRepository.java:57-66`, `GroupRepository.java:27-36`), and it decides from the locked row. After waiting, READ COMMITTED returns the newest version, so a waiter behind an archive reads ARCHIVED.
   - The archives take the owner row with their versioned `saveAndFlush` UPDATE, first and as `FOR NO KEY UPDATE` (`LeagueServiceImpl.java:255`, `GroupServiceImpl.java:208`). `updateLeague` and `updateGroup` take it with their UPDATE at the commit flush (`:234`, `:190`), after unlocked reads and holding nothing.
   - `FOR SHARE` conflicts with both. It does not conflict with other share lockers or with FK `KEY SHARE`, so concurrent gated writes on games of one league do not block each other.
   - Rejecting `KEY SHARE` for the gate is correct: it would not exclude `FOR NO KEY UPDATE`.
   - The only other writers of `league` or `casual_group` rows are create, update and archive (grep of `leagueRepository.save*` and `groupRepository.save*`).
2. **Each league shape beside both archives** (`LeagueServiceImpl.java:241-266`: league → owner invitations and links → games in id order → seasons at commit; `GroupServiceImpl.java:198-234`: group → series in id order → owner invitations and links → games).
   - **A** (`GameLifecycleServiceImpl.java:72-198`, `GameServiceImpl.java:400-475`, `GameParticipantServiceImpl.java:367-415`). Owner S, then game `FOR NO KEY UPDATE`, then for C7 `game_result` (`GameResultFinalizationHook.java:41-60`), the same order as A2b-1's league writers. `deleteGame`'s cascade (game DELETE, then `game_result`, invitations, stats, team instances, `occurrence_rsvp` SET NULL) is all behind the owner and the game.
   - **B** (`:417-487`). Owners, then games through the ordered finder.
   - **C** (`:893-912`, `:243-257`). Owner S, then `team_instance`, then roster `ON CONFLICT DO NOTHING` inserts (`TeamInstanceRepository.java:62-100`), serialized by the team-instance lock.
   - **D.** Inserts and deletes of child rows only. Their FK `KEY SHARE` on `game` is compatible with the sweep's `FOR NO KEY UPDATE`, and the sweep's game UPDATE is NO KEY. `Game` is `@DynamicUpdate` (`Game.java:36-37`), so only `game_status` and the audit columns are sent, and no column of `game`'s unique indexes (PK, `game_series_occurrence_uidx`) changes.
   - **Third rows.**
     - The archives revoke owner `invitation` and `invite_link` rows. Core writes `game_invitation`, a different table.
     - Seasons are taken only by X3's insert (`KEY SHARE`, which is compatible) behind the league lock.
     - Team instances and `game_result` are never locked by an archive.
     - Unique-index waits (stats PK, `individual_participant_game_user_uq`, `game_invitation`) are waits between writers that both hold share locks. An archive cannot be part of such a cycle.
   - No inverted pair on the league side.
3. **Internal callers** (my grep of every call into `GameService`, `GameLifecycleService`, `GameParticipantService`, `GameInvitationService` and the statistic services from outside their controllers). The list is X1–X5 plus departure (DB-C1).
   - `cancelForOwnerArchive` is `MANDATORY` and ungated. It runs under the archive's stronger owner lock.
   - `finalizeForConfirmedResult` and `unfinalizeForVoidedResult` run behind A2b-1's league lock.
   - `createScheduledGame` is `REQUIRES_NEW` (`LeagueScheduleServiceImpl.java:141-152`). Its batch loop (`:203-220`) has no outer transaction. P1's gate re-locks a league the same transaction already holds, which is a no-op. Before that it holds only `KEY SHARE` rows from the game insert.
   - The archive events' listeners are `@ApplicationModuleListener` (`LeagueChatRoomSyncListener.java:99-110`, `LeagueNotificationFanoutListener.java:141-142`). They run after commit, so no gated method runs inside an archive transaction, where the gate would read ARCHIVED and refuse.
   - League departure and every other league writer reach no gated core method.
4. **The unlocked owner read** (Q2).
   - Owner columns are written only at insert (`GameServiceImpl.java:374, 376`). No path deletes a league, group or organization (grep of `*Repository.delete*` and `delete from`), so the `ON DELETE SET NULL` FKs (`V1:1713-1714`) never fire.
   - `@DynamicUpdate` never resends `league_id` or `group_id`, and `game_league_or_group_not_both` (`V1:1721-1722`) holds.
   - A game deleted between the pre-read and the lock comes back empty from the locked or unlocked load, which gives the method's not-found answer.
   - An ownerless game takes no lock, is covered, and is never archived (plan: "idsFound" is every returned row).
   - A game inserted earlier in the same transaction (X3, X4) is flushed by the JPQL projection on `Game`. It has a sequence id (`Game.java:45-47`), and the flush mode is the default AUTO (no override in `application.yaml`).
5. **Batches across owners** (Q4). An archive holds one owner row. An archive waiting on its UPDATE holds nothing. A batch locks games only after all its owners. So when a batch waits on an archive, that archive never needs anything the batch holds, and two batches never wait on each other at the owners. This holds in every combination of batches and archives, with or without the ascending order (DB-M6.4).
6. **Timeouts and what each side gets.**
   - A gated write behind an archive held for more than 10 s gets `55P03`, then a top-level `INTERNAL_ERROR`, with nothing changed (pinned in Task 2, DB-M1).
   - An archive behind a share holder for more than 10 s fails in `saveAndFlush` with the same class and rolls back whole.
   - `updateLeague` fails at commit. All of this is covered by O-A2b3-1.
   - No gated path makes an external call while holding the lock. The game-invitation notification is an `@ApplicationModuleListener` (`CoreEventNotificationListener.java:28-38`). `endLivestreamByUserAndGame` is a DB update (`GameMediaServiceImpl.java:290-300`).
   - The starvation estimate is reasonable. The UPDATE needs a gap with no share holder, and at λh ≈ 0.15 the busy periods last about 15 ms.
7. **Viewer flags** (Q7). `viewerCan` is a `@BatchMapping` (`GameController.java:252-264`), so `capabilitiesFor` runs once per list. `archivedOwnerGameIds` takes the owner ids from games already loaded (`GameCapabilityServiceImpl.java:116`) and issues at most one `id in (…) and status = …` query per owner type (`OwnerArchiveGate.java:44-52`), on the primary key. There is no N+1, and nothing for an anonymous viewer.
8. **No DB change.** Every new read uses a primary key: `game.id in`, `individual_participant.id in`, `team_instance.id`, and the owner rows. No index is needed. No query-plan claim in the plan depends on an `EXPLAIN`; the cost figures are marked as estimates.
9. **The Task 8 reorders themselves.**
   - Materialize and withdraw become group S → series → (RSVP rows) → core. `createGameSeries` becomes group S → series insert. Against `archiveGroup` (group → series), the RSVP and standing-RSVP writers and series admin writes (series only, deciding ENDED under the series lock), `updateGroup` and the series jobs, there is no inversion.
   - The materializer's game insert takes `KEY SHARE` on its own locked series and group.
   - "`createGameSeries` is checked under the group lock" is right. An archive that waits for it runs its series select after it commits, then ends the new series.
   - The other `requireActive` callers (`GameSeriesServiceImpl.java:305, 425`) decide under the series lock and can stay as they are.
10. **RED claims of the league race rows.** Without the gate, each archive-in-flight row's waiter does not block (past games, which the holding archive never locks), and each write-in-flight row's archive does not wait at `LEAGUE_UPDATE`. Mutation checks Task 2 (b), Task 4 (a)/(b), Task 5 (c) and Task 8 (b)/(c) bite as described.
11. **A2b-2 rows rewritten or replaced.**
    - The `startGame` row keeps its outcome (IN_PROGRESS, `cancelled 0`). DB-M4 restores the stale-entity pin.
    - The batch row's id-order pin moves to the raw-holder row, which keeps DB-I2's descending-order mutation. A batch can no longer reach the sweep, because it holds the league share lock.
    - The materialize rows keep "the new game is cancelled" at their new wait site.

## Questions I could not settle from the code

1. **Queue order in DB-I1's three-party row.** I expect the UPDATE that queued first behind the raw holder to win after the release, because it holds the heavyweight tuple lock and the later `FOR SHARE` queues behind it. The first run should record it. If the order ever flips, the row still passes with the reorder, and under the mutation the probe still fails.
2. **Hibernate 7's flush before the native `for share`.** It is a full flush under JPA bootstrapping, as A2b-2 already relied on for its id query. In X4, withdraw and departure it sends the RSVP, membership and new-game changes before the share lock. None of them locks a row an archive needs (the RSVP rows are already held by the same transaction). The materialize, schedule and departure tests exercise it. No log was read.
3. **The input caps of the individual-participant batches** (DB-M5): not found by grep.

## Verdict

**Sound with changes.** Tasks 1–7 are sound as written, apart from the Minor fixes: the lock-timeout tester (DB-M1), the owner comparison (DB-M2), the order of the two-league row (DB-M3), the restored pin (DB-M4) and the text fixes (DB-M5, DB-M6). Task 8 is unsound until departure takes the group lock before the series locks in the same commit (DB-C1), and until its proof that the order matters is restated, with the three-party row added if wanted (DB-I1).

## Re-review of the revised plan (2026-11-18)

I re-read the revised `plan-A2b3.md` (1,562 lines): D1–D10, F30–F32, O-A2b3-1, Tasks 1, 2, 4, 7, 8 and 9 in full, and the rest for anything that touches locking. I checked against the code where a claim rests on it:
- the departure path (`GroupMembershipServiceImpl.java:131-165`, `OccurrenceRsvpServiceImpl.java:260-307`);
- the harness's waiter detection (`GameRowLockGate.java`, `BLOCKED_BEHIND_HOLDER_SQL` and `LOCK_WAITS_BEHIND_HOLDER_SQL`, which follow `pg_blocking_pids` transitively);
- the batch DTO caps;
- `GameCapabilityServiceImpl.buildChecks` (`:149-215`).

Task numbers below are the revised ones. Nothing was run.

### Status of each finding

| Finding | Status | Evidence |
|---|---|---|
| **DB-C1** | **Resolved** | See "DB-C1 in detail" below. |
| **DB-I1** | **Resolved**, with one wording slip (DB-M7) | D10 now describes the harness correctly. Task 2 Step 5 (a) and Task 9 Step 5 (a) and (b) say what really fails. The two three-party rows follow the shape I proposed. See "DB-I1 in detail" below. |
| **DB-M1** | **Resolved** | Task 2's lock-timeout row raises both the WebTestClient timeout and the GraphQlTester timeout, and asserts one `INTERNAL_ERROR` with `.path("startGame").pathDoesNotExist()`. D3 states that the field is absent, not null. |
| **DB-M2** | **Resolved** | `requireCovers(Game)` throws a dedicated `GameParentLockMismatchException` (top level) unless the pre-read holds the game and both parent ids match (D2). It has a unit test for a different league (Task 1). The dedicated type also keeps it from being caught as the `IllegalStateException` that `updateGame` maps to a date error. That is an improvement on what I asked for. |
| **DB-M3** | **Resolved** | In Task 4's two-league row, B is `secondLeague()`, the test asserts `B.leagueId() > A.leagueId()` first, and it expects the read-only answer for game b. |
| **DB-M4** | **Resolved** | `archive_upcomingGameStartedByARawHolder_waitsOnIt_thenSkipsIt` holds a raw `update game set game_status = 'IN_PROGRESS'`. The archive waits at `GAMES_IN_ID_ORDER_LOCK`, then skips the game (`cancelled 0`). Mutation (c), a stale `findAllById` before the lock, bites. The raw UPDATE takes `FOR NO KEY UPDATE`, because no key column changes, so the archive's ordered select waits on it as described. |
| **DB-M5** | **Resolved** | O-A2b3-1 now names the parent count per request: one for most mutations, at most 20 for team-instance batches, and no cap for the individual-update, individual-remove and team-instance-remove batches. I confirmed F30: `UpdateTeamInstancesInputGraphQLDto` has `@Size(max = 20)`. `UpdateIndividualParticipantsInputGraphQLDto`, `RemoveIndividualParticipantsInputGraphQLDto` and `RemoveTeamInstancesInputGraphQLDto` have only `@NotEmpty`. One addition, not required: an uncapped batch also means one `for share` round trip per distinct league before authorization. A cap on those three inputs would be a fitting item for Later. Accepting the residual remains reasonable. |
| **DB-M6** | **Resolved** | D3 now covers all five points: series and game locks are `for no key update` (F31), shape D's FK parents, the real reason multi-parent batches are safe with the order kept as a backstop, three statements for id-addressed writes, and the A2b-2 consequence for leagues only, and for groups only with Task 9 and its departure lock. |

### DB-C1 in detail

**Where the fix is.** The departure fix is in Task 9's single commit as D9 item 3 and Task 9's Files list. The first statement of `dropRsvpsForDepartedMember` becomes `ownerArchiveGate.lockArchived(OwnerType.GROUP, groupId)`, before `findByGroupIdAndStatusOrderByIdAsc`. It locks and never refuses, and the comment says so.

**Where it is recorded:**
- D1 X7;
- D3 shape I;
- D7;
- D9 "Why 1 cannot ship without 2 and 3";
- F8 and F9;
- O-A2b3-3 and O-A2b3-4.

**Tests:**
- `dropRsvpsForDepartedMember_locksTheGroupBeforeTheSeries` (InOrder) and `…_archivedGroup_doesNotRefuse`;
- the two-party rows `leaveGroupInFlight_…` (`GROUP_UPDATE`) and `archiveGroupInFlight_leaveGroup_…_thenLeaves` (`GROUP_SHARE_LOCK`, with the series probe);
- the guards `leaveGroup_archivedGroup_stillSucceeds` and `removeGroupMember_archivedGroup_stillSucceeds`;
- mutations (b) (drop the lock) and (c) (make it refuse);
- Task 10's grep that the lock in `OccurrenceRsvpServiceImpl` is `lockArchived`.

**Lock sequence of a departure after the fix:**
1. The membership UPDATE. It is flushed by the native `for share`'s full flush, or later. No FK column changes, so it takes no `KEY SHARE` on the group.
2. The group, `for share`.
3. Every ACTIVE series, in id order.
4. The RSVP rows of each date.
5. The core participant writes, whose gate re-locks the group with no wait.

**Against the other paths:**
- **`archiveGroup`** (group, then series, then games). Archive first: the departure waits at the group while holding only its own membership row, which no archive touches. Departure first: the archive's UPDATE waits on the departure's share lock while holding nothing. No cycle.
- **Materialize and withdraw (reordered).** All take the group in share mode, which never conflicts. The series come next, and the departure takes all of them in id order in one statement. A materialize or withdraw takes one series and no other series, so either the departure waits on it while holding only lower ids, or it waits on the departure while holding nothing. RSVP rows come only after the series lock on both sides.
- **Two departures in one group.** The group in share mode, then series in id order.
- **Other writers of the membership row.**
  - The A2a join path takes the group share lock, then the invitation, then the membership. A departure that holds the membership row waits on the group only while an archive holds it in an exclusive mode, and an archive cannot hold it while a join holds its share lock. A queued archive does not make the departure's share request wait.
  - `changeRole` writes the membership row only.

No inverted pair remains.

### DB-I1 in detail

**What the harness does.** Because `awaitWaitersOn` follows `pg_blocking_pids` transitively from the holder, a writer queued behind the archive is seen on its own statement. That holds whether it waits on the archive's tuple lock or directly on the raw holder.

**With the reorder.**
1. The archive's UPDATE waits on the raw holder while holding the heavyweight tuple lock.
2. The writer's `FOR SHARE` conflicts with the raw `FOR NO KEY UPDATE`, so it queues behind the archive.
3. On release, the archive goes first: it updates the group, locks the free series, ends them, cancels the future game and commits.
4. The materializer then reads ARCHIVED and answers `GroupArchivedError`. The departure finds no ACTIVE series and succeeds. Both rows pass, and the series probe passes because the writer holds no series.

**Under mutation (a) or (b).**
1. The writer locks the series. They are free, because the archive is still queued on the group.
2. The materializer's game insert takes `KEY SHARE` on the group, which is compatible with the raw holder.
3. The writer reaches P2 or P14's gate and queues on the group behind the archive. The probe fails.
4. Without the probe, the release lets the archive update the group and then wait on the series, while the writer waits on the archive. That gives `40P01` deterministically.

So both rows deadlock under their mutation and pass without it, as the plan says.

### New findings

#### DB-M7 (Minor) — Two statements about the three-party rows are wrong; the rows themselves are right

- **Plan:** Task 9 Step 2 ("Both three-party rows fail at `awaitWaitersOn(GROUP_SHARE_LOCK, 1)`: … the materialize or departure blocks at the series select behind the archive instead"), and the materialize row's comment in Task 9 Step 1 ("with the reorder the row passes in either order").
- **Evidence and why:**
  1. **RED.** At RED the archive is still queued on the raw group holder and has locked no series. So the materialize or departure does not block at all: it locks the free series, the group half takes no lock, and it commits. The row still fails at `awaitWaitersOn(GROUP_SHARE_LOCK, 1)`, so RED is valid, but the reason given is wrong.
  2. **"Either order."** If the materializer ever won the queue, it would complete, and the archive would then cancel its game. The row's expected `GroupArchivedError` / "no game" would fail. Only the departure row passes in either order: leaving succeeds and the game ends up CANCELLED either way. Archive-first is what PostgreSQL's tuple-lock queue gives (above), so this is wording, not a flaw.
- **Change:**
  - Step 2: "the writer does not wait at all: the archive is still queued on the raw group lock, so the series are free and the materialize or departure commits; `awaitWaitersOn(GROUP_SHARE_LOCK, 1)` times out".
  - Materialize row comment: "expects the archive, queued first, to win (tuple-lock queue order); the first run records it". Drop "passes in either order" there, and keep it only for the departure row.

#### Checked in the revision's additions, nothing found

- **No new lock statement in `src/main`.** The only new SQL lock is the test constant `GROUP_ROW_LOCK` (`select id from casual_group where id = ? for no key update`), the three-party raw holder. The Global Constraints and Task 10's grep still ban lock text in `src/main`. Task 9 reaches the group share lock earlier on three paths, always through `OwnerArchiveGate`.
- **The split statistics authorization loop (Task 7).**
  - It changes no lock order: the parent lock is still taken before `getGamesAndValidateType`, and nothing is locked after it.
  - It adds no query. The per-request `canUserPerformActionStrict` call already existed (one Cerbos call per request), the existing statistic entities are loaded beforehand by `findAllByGameAndUserIdPairs`, and `requireWritable(Map)` is in memory.
  - The entity builds move after the read-only check, so no managed entity is dirtied before a refusal. Even before the split, a refusal would have rolled back.
- **The `leave` flag's read path (Task 8).**
  - It adds one synthetic resource (`team-instance:game-<id>:self`) or one action (`DELETE` on the existing individual resource) to the same Cerbos batch.
  - It reuses `viewerParticipates` and the per-game resolvers that `buildChecks` already calls (`GameCapabilityServiceImpl.java:153-156`), so there is no new database query.
  - The parent lookup stays one unlocked primary-key query per parent type per batch.
- **The extra guards** (leave and remove on an archived group, the F32 tests that change, the two-league id assertion). They are read paths or answer checks, with no locking effect.
- **`GameParentLock.writable` and the pre-read stubs** in unit tests. Test-only.

### Verdict on the revision

**Sound with changes.** One Minor wording fix remains (DB-M7). Every earlier finding is resolved, Task 9's group half is now free of inverted pairs (the departure is included), and the three-party rows will deadlock under their mutations and pass without them.
