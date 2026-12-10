# 0109 B2a-2 plan: database review

Reviewer seat: database-reviewer (`.claude/agents/database-reviewer.md`), with `postgres-patterns` and `jpa-patterns`.

What I reviewed: `plan-B2a-2.md` (all of it), `design.md` (§3 D-L7, §4 with the JPA paragraph, §15 rows DB-I2, DB-I3, DB-N4 to DB-N7) and `design-db-review.md`. I read them against the worktree at `4d32d62c`: `V1__initial_schema.sql`, `GameParticipantServiceImpl`, `UserRosterCommands`, `GameWriteGate`, `GameRepository`, `TeamInstanceRepository`, `IndividualParticipantRepository`, `AbstractStatisticService` and its subclasses, `Game`, `IndividualParticipant`, `TeamInstance`, `GameResult`, the lock test kit, and the Hibernate 7.4.15 bytecode that Boot 4.2.0 pins.

The review was read-only: no Gradle run, no database run, no EXPLAIN executed.

**Result: 0 Blocker, 1 Major, 7 Minor.**

---

## Major

### 1. Tags, the "added you" notification and `rejoined` are computed from the request, not from what was written. A batch add to a full team tags and notifies someone who was never added.

**What is wrong.**
- D15 (plan line 214) passes `added` the accounts that D12 (lines 204-208) predicts will be "newly on the game". That set is computed from the request before the delegate writes.
- D21 (line 231) clears the caller's self-removal record when "the caller's id is among the requested ids".
- Both assume the delegate writes every requested account. `addUsersToTeamInstance` does not:
  - On a capped format it runs a single all-or-nothing native insert: `… WHERE (count existing) + (count new) <= :maxTeamSize … ON CONFLICT DO NOTHING` (`TeamInstanceRepository.java:87`).
  - When the team is full, that insert writes 0 rows. The delegate only logs at DEBUG (`GameParticipantServiceImpl.java:914-927`) and returns the team as success.
  - Capped formats: basketball, pickleball, volleyball and football formats all return a `maxTeamSize` (`*Format.getMaxTeamSize`). A logged doubles game has full sides by construction.

**Failure scenario.**
1. Dev logs pickleball doubles with Ana on his side, so the team is full at 2.
2. Dev calls `addUsersToTeamInstance(teamA, [Ben])`. The insert writes 0 rows and the response looks like success.
3. Task 7 then inserts `game_tag (g, Ben, Dev)` and publishes `AddedToGameNotificationEvent`. Ben is told he was added to a game he is not on.
4. Later Dev frees a slot and adds Ben for real. D12 sees Ben on no side, so he counts as "new". `added` inserts `game_tag (g, Ben)` again and fails on `game_tag_pkey`.
5. That gives exactly the WARN-with-DETAIL log line, and the failed mutation, that Global Constraints and K5 (line 877) say cannot happen.
6. The same gap applies to D21. A manager re-adding themselves through a dropped batch insert has their `game_self_removal` row deleted while they are still off the game, so a co-organizer can then add them back. That defeats T5.

**Change to the plan.** Derive both from the write, the same way D8 derives "left":
- In `UserRosterCommands`, for each recorded game in the request:
  - `before` is D12's locked read (team rosters plus individual user ids), which the plan already takes under the lock.
  - After the delegate returns, run `teamInstanceRepository.flush()` and the same two reads again to get `after`.
  - `added(gameId, after − before − {callerId}, callerId)`.
  - `rejoined(gameId, callerId)` only if `callerId ∈ after − before`.
- D12's prediction stays, but only for the refusals (DUPLICATE_PLAYER, SIDE_SIZE, PlayerLeftGameError).
- Put the before/after helper in `RecordedGamePlayers` (for example `Set<Long> accountsOn(Long gameId)`), so D8 and D15 share one definition.
- Add a test to Task 7: `addUsersToTeamInstance_fullTeamOnARecordedDoublesGame_noTagNoNotification` (game_tag rows = 0, `awaitNotificationCount(friend, 0)`).
- Change Task 7's required mutation to "pass `added` the requested ids", which both this test and Review Focus 2 catch.

---

## Minor

### 2. `UserRosterCommands.updateTeamInstances` locks standalone games before the parent and group/league games that the delegate locks next. On a mixed batch this inverts the order and can deadlock.

**What is wrong.**
- D4 (line 171) has admission lock only the batch's standalone games.
- The delegate then runs `lockParentsOf(allGameIds)` and `findWithLockByIdInOrderByIdAsc(allGameIds)` for every game in the batch, group and league games included (`GameParticipantServiceImpl.java:445-449`).
- For a batch over standalone game 7 and group game 5, the order becomes 7 → group share → 5 → 7.
- Every other multi-game path takes 5 before 7: score-only `updateTeamInstances` goes straight to the delegate, and stats batches take `FOR SHARE` in id order.
- The plan's own test pins this order: `updateTeamInstances_locksOnlyTheStandaloneGames_inOneIdOrderedCall` (line 356, "teams on games 7, 3 and a group game 5").

**Scenario.**
- Transaction A (roster batch for games {5, 7}) holds 7 and waits for 5.
- Transaction B (a score-only `updateGameParticipants` batch, or a stats `saveStatsBulk`, over {5, 7}) holds 5 (`FOR NO KEY UPDATE`, or `FOR SHARE`) and waits for 7.
- PostgreSQL reports 40P01 after `deadlock_timeout` and aborts one of them, which returns a top-level INTERNAL_ERROR. No data is harmed.
- It needs two concurrent multi-game batches that mix a standalone game with a group or league game. That is rare, but it is a new cycle, and K2 (line 874) claims there are none.

**Change.** In D4, for `updateTeamInstances`:
- When every found game is standalone, keep the plan.
- Otherwise run `gameWriteGate.lockParentsOf(allGameIds)` and then `gameRepository.findWithLockByIdInOrderByIdAsc(allGameIds)`. This is the delegate's exact sequence, moved earlier in the same transaction. It adds no lock the transaction would not take anyway, so DB-I3 is no worse.
- Rewrite the test as `updateTeamInstances_mixedBatch_locksParentsThenAllGamesInIdOrder`.
- Alternative: refuse multi-game batches that carry `userIds`, the way `createTeamInstances` refuses mixed games (`IllegalArgumentException`). This is simpler, but it changes the API.

### 3. Several Task 2 and Task 4 integration tests wait for a lock SQL that D5's removal paths never issue.

**What is wrong.**
- D5 (line 175) locks through `findWithLockByIdInOrderByIdAsc`, even for a single game. That renders `… where g1_0.id in ($1) order by g1_0.id for no key update`.
- `SINGLE_GAME_LOCK = "id=$1 for no key update"` (`GameRowLockSemanticsIntegrationTest.java:28`) matches only `findWithLockById`.
- `ArchiveRaceSupport.java:33-36` states this outright: "The single-row finder renders `id=$1 for no key update`, which this never matches." It defines `GAMES_IN_ID_ORDER_LOCK = "id for no key update"` for the ordered form.

**Scenario.** These tests wait for a waiter that never matches, so they time out and never reach GREEN:
- `removeUserFromTeamInstance_onAStandaloneGame_waitsOnTheGame_withoutHoldingTheTeam` (line 373, `awaitWaiterOn(SINGLE_GAME_LOCK)`);
- `deleteGame_andAMemberRemoval_onOneStandaloneGame_bothFinish` (line 381, `awaitWaitersOn(SINGLE_GAME_LOCK, 2)`; deleteGame matches but the removal does not);
- `removal_waitsForAStatsSaveInProgress_thenDeletesItsRow` (line 502);
- probably the two `delete…_waitsOnTheGameLock` tests too.

**Change.**
- Removal waiters use the ordered fragment (move `GAMES_IN_ID_ORDER_LOCK` to the shared gate or a constant both classes can see).
- The deleteGame test waits for one `SINGLE_GAME_LOCK` waiter and one ordered waiter, whichever is the waiter.
- Admission (D4, one game) still uses `findWithLockById`, so `SINGLE_GAME_LOCK` stays correct for `addUserToTeamInstance_onAStandaloneGame_waitsOnTheGameLock` and the Task 7 concurrent-adds test.

### 4. The `Persistable` duplicate-key tests would pass for the wrong reason, and the "first tagger kept" read cannot run.

**What is wrong.** Task 1 lines 307-309 and 314. These are `AbstractDataJpaTest` tests, so `@DataJpaTest` and one transaction per test.
- A second `save(new GameTag(g, u, t2))` while the first instance is still managed makes Hibernate refuse the `persist` in memory. It throws `EntityExistsException` ("a different object with the same identifier value was already associated"), which Spring translates to a `DataIntegrityViolationException`.
- So the test passes without the database ever seeing the second INSERT, and the message does not name `game_tag_pkey`. B2a-1 D3's schema tests assert the constraint name.
- If the test flushes and clears between the two saves, the database does raise 23505 on `game_tag_pkey`. But PostgreSQL then aborts the test transaction, so the follow-up read "the row's tagged_by_id is the first tagger" fails with "current transaction is aborted".

**Change.**
- `saveAndFlush(first); entityManager.clear(); assertThatThrownBy(() -> repo.saveAndFlush(second)).isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("game_tag_pkey")`.
- Drop the read. "First tagger kept" is what the throw proves: without `Persistable`, `merge` returns normally after a SELECT and an UPDATE, so the required mutation still fails the test.
- Do the same in `GameSelfRemovalRepositoryTest.save_sameKeyTwice_failsOnThePrimaryKey`.
- Add DB-N7's second half, "no SELECT is issued", with the precedent `GameResultRepositoryTest.PersistableContract.saveOfNewEntityIssuesSingleInsertNoSelect` (`:44-62`): `getEntityInsertCount() == 1`, `getEntityLoadCount() == 0`.

### 5. The block check still decides "added by someone else" from the roster read before the lock.

**What is wrong.**
- D4 (line 173) says the `teamAccess` rosters read before the lock "are used only for the authorization targets" and that plan-B0 K6 is closed. The code says otherwise:
  - `admitToTeams` builds the block-check input from `addedBySomeoneElse(add.userIds(), add.roster())`;
  - `add.roster()` is `team.rosterUserIds()` from `teamAccess`, which is read unlocked before authorization (`UserRosterCommands.java:187-189, 211-218, 275-281, 373-384`).
- D14 moves the block query after the lock, but it keeps that input.

**Scenario (planned or recorded game).**
1. X is on team A. X then blocks the owner O.
2. An editor removes X.
3. In the same few milliseconds O re-adds X.
4. O's pre-lock roster still lists X, so X is left out of `blockedAmong`. After the lock X is not on the team, and the delegate adds X across the block.
5. On recorded games the self-removal check (D13) runs on locked data. The block check does not.

**Change.**
- After the D4 lock, re-read the rosters of the target teams and use them for `addedBySomeoneElse` (step 4) and for the interim refusal:
  - on recorded games, D12's `findRosterRowsByGameId`, which the plan already runs;
  - on planned games, `findRosterRowsByIdIn(teamIds)` again.
- Keep the `teamAccess` read for the Cerbos targets only, as D4 says.
- Correct D4's sentence. Add `blockCheck_usesTheRosterReadUnderTheLock` (InOrder: `findWithLockById`, then the roster re-read, then `blockedAmong`).

### 6. Admission decides "recorded" from the row read before the lock.

**What is wrong.**
- Steps 5 and 6 and the interim refusal are gated on `game.scope().recorded()`, which `GameAuthScope.of(GameAuthRow)` computes from the unlocked scalar read (`UserRosterCommands.java:360-371`).
- The plan reads every other deciding fact under the lock. DB-N5 asked the removal paths to "read `isRecorded()` from the locked game", and D8 does that.
- This is safe in B2a-2, because `result_recorded_at` is written only at insert (`logGame`).
- In B3, `recordGameResult` flips a planned game to recorded under the game lock. An add that read "planned" before the lock would then skip DUPLICATE_PLAYER, PlayerLeftGameError and the tag on a game that is recorded by the time it writes.

**Change.** In D4, keep the `Game` that `findWithLockById` returns and gate steps 5, 6 and 8 on `lockedGame.isRecorded()`. It costs nothing, because the lock already loads the entity.
- For the batch form, use the list returned by `findWithLockByIdInOrderByIdAsc`.
- "Standalone" can stay on the scalar read: `game_recorded_standalone` (`V1:1679-1680`) and insert-only parent columns keep it stable.

### 7. Where D8's `before` read goes in `updateTeamInstances`, and its cost on score-only writes.

**What is wrong.**
- Hibernate's AUTO flush runs before any JPQL query whose tables have pending changes.
- In `updateTeamInstances` the loop calls `updateTeamInstanceFields` per request, replacing `roster` (`GameParticipantServiceImpl.java:486-514`).
- If an implementation reads a game's `before` lazily inside that loop, `findUserIdsByGameId` flushes earlier roster replacements of the same game into its own "before". The result is a wrong `left`. For example, team A drops X and team B adds X; if `before` for that game is taken after A's request, X is missing from `before`.
- D8 (lines 192-196) also gives no gate on `userIds`. Every score-only `updateTeamInstance(s)` on a recorded game would pay four reads and a flush.

**Change.** State in D8:
- "compute `before` for every recorded game of the batch right after `requireWritable`, before the first `updateTeamInstanceFields`";
- "skip D8 for a request (single) or a game (batch) where no request carries `userIds`".

The existing required mutation (per-team diff) does not catch the lazy-read form. Add a unit test with two requests on one recorded game where the first request removes the account and the second adds it: `left` not called.

### 8. Write down that nothing may upgrade a share-locked game in the same transaction.

**What is wrong.**
- D6 makes stats saves hold `FOR SHARE` on `game` (lines 181-185).
- That is deadlock-free today only because the statistic module never writes `game` and never calls `findWithLockById`. I grepped `statistic/` and found no `game.set…` and no `GameRepository` use.
- If two concurrent saves on one game both hold `FOR SHARE` and both then ask for `FOR NO KEY UPDATE`, for example a later "mark stats recorded" or a `@DynamicUpdate` flush of a dirtied `Game`, that is the textbook share-to-exclusive upgrade deadlock.

**Change.**
- Add one sentence to the `GameWriteGate.shareLockGames` Javadoc (which the plan already writes): "A transaction holding this lock must not write the game row or take `findWithLockById` on it; two concurrent savers would deadlock on the upgrade."
- Optionally, add a unit guard in `AbstractStatisticService` tests that `gameRepository` sees no `findWithLock*` call.

---

## Verified, and inferred

**Verified (read in code or bytecode):**

*Hibernate and the lock SQL*
- Hibernate 7.4.15.Final is the version Boot 4.2.0 pins (`spring-boot-dependencies-4.2.0.pom:71`). With it, `@Lock(PESSIMISTIC_READ)` renders `for share` on PostgreSQL:
  - `PessimisticLockKind.interpret` maps `PESSIMISTIC_READ` to `SHARE`;
  - `StandardLockingClauseStrategy.renderLockFragment` calls `Dialect.getReadLockString` for `SHARE`;
  - `PostgreSQLDialect.getReadLockString` returns `" for share"` (or `" for share of <alias>"`), with no suffix at the default timeout;
  - `getForUpdateString` is `" for no key update"`.
  - The plan's `GameRepositoryLockSqlTest` regex matches that output.
- `findWithLockByIdInOrderByIdAsc` renders a different waiter text from `findWithLockById` (`ArchiveRaceSupport.java:33-36`), as finding 3 relies on.

*Write paths*
- `addUsersToTeamInstance`'s silent all-or-nothing capped insert (`TeamInstanceRepository.java:87`, `GameParticipantServiceImpl.java:914-927`) and the capped formats.
- `updateTeamInstances` locks all of the batch's games, group and league included (`:445-449`).
- `UserRosterCommands` takes the roster and recorded flag from unlocked projections.
- No stats table is referenced by another table's foreign key (grep of V1), so the hook's bulk deletes bypass no JPA cascade.
- The statistic module never writes `game`. `convertSaveRequestsToEntities` loads no `Game` before the point where D6 inserts the share lock (only `getReferenceById` on users), so the `FOR SHARE` load is the first `Game` load and its state is current.
- There is no account-deletion path in the application, so the `playground_user` FK actions are reached only by hand-run SQL today.

*Schema and JPA*
- `game_recorded_standalone` exists (`V1:1679-1680`), so recorded implies standalone, and D4/D5's "standalone only" lock covers every recorded game.
- `ddl-auto: validate`, so the new mappings are checked against V1 at startup.
- `AbstractDataJpaTest` is `@DataJpaTest`, so each test runs in one transaction.

**Inferred (not run):**
- Hibernate's in-memory `EntityExistsException` for a second `persist` of the same id in one persistence context (finding 4), and PostgreSQL's aborted-transaction state after 23505.
- The deadlock cycles in findings 2 and 8. They follow from PostgreSQL row-lock conflicts and are not reproduced.
- The expected plans below.

---

## Query cost on the hot paths (expected plans)

| Path | Statement | Expected plan, and the index that serves it |
|---|---|---|
| Admission, every add on a standalone game | `select … from game g1_0 where g1_0.id=$1 for no key update` | Index Scan `game_pkey` → LockRows |
| Admission, recorded: rosters (D12) | `team_instance ti left join team_instance_members … where ti.game_id=$1` | Index Scan `team_instance_game_name_id_idx` (leading `game_id`) → Nested Loop Left Join → Index Only Scan `team_instance_members_pkey`. Hibernate may add a `playground_user` pkey probe for `u.id` |
| Admission, recorded: singles rows and count | `… from individual_participant where game_id=$1 [and user_id is not null]`, `count(*) … where game_id=$1` | Index Scan or Index Only Scan `individual_participant_game_id_idx` |
| Admission, recorded: self-removed (D13) | `select user_id from game_self_removal where game_id=$1 and user_id = any($2)` | Index Only Scan `game_self_removal_pkey` |
| Admission: block | existing `blockedAmong` | `user_block_blocker_blocked_ux` / `user_block_blocked_id_idx` (unchanged) |
| Stats save (every save) | `select … from game where id = any($1) order by id for share` | Index Scan `game_pkey` → LockRows. It writes lock bits into the tuple, and concurrent sharers produce a MultiXact (negligible at this volume) |
| Removal, recorded: hook | `delete from <x>_stats where game_id=$1 and user_id = any($2)` | Index Scan `<x>_stats_user_game_uq (user_id, game_id)` or `<x>_stats_game_id_idx`; both fine |
| Removal, recorded: tag delete, self-removal existence | PK predicates | `game_tag_pkey`, `game_self_removal_pkey` |
| Game read, `selfRemovedUsers` (batched) | `game_member where game_id = any($1) and user_id=$2`; `game_self_removal where game_id = any($1)` | Index Scan `game_member_game_user_uq`; Index Scan `game_self_removal_pkey` (leading `game_id`). One query each per page of games, so no N+1 |
| Notifications `game` / `addedBy` | batch mappings | existing batched loaders (no N+1) |

No missing index. None redundant:
- `game_tag_user_idx` and `game_self_removal_user_idx` serve the `user_id` FK cascades (and B2b's "my tags").
- `game_tag_tagged_by_idx` (partial) serves `ON DELETE SET NULL`. The RI query's `tagged_by_id = $1` is strict, so it implies the partial index's predicate.

---

## Checked and found sound

**Schema**

*`individual_participant_identity` CHECK*
- It admits exactly (user), (guest) and (vacated). Each of the other three columns' combinations, and the all-NULL row, is refused.
- Every atom is `IS [NOT] NULL`, so the CHECK can never evaluate to NULL and pass by default.
- Existing guest rows and every existing writer satisfy it.
- The vacate is one full-row UPDATE (`IndividualParticipant` has no `@DynamicUpdate`).
- The partial unique and lookup indexes on `user_id` and `guest_participant_id` ignore vacated rows, so several vacated rows can coexist.
- Readers tolerate a row with neither id:
  - `findUserIdsByGameId` filters `user_id IS NOT NULL`;
  - `findUserIdsInGame` uses `IN`;
  - the feed and `GameQueryBuilder` compare `ip.user_id` to a parameter;
  - the `participant` batch mapping skips the row;
  - `GameNotificationListener` filters nulls.
- No `@EntityGraph` or join goes through a user association: `IndividualParticipant.userId` is a plain column.

*The two new tables*
- `game_tag` and `game_self_removal`: composite primary keys, named FKs in V1 style, `game_id` `ON DELETE CASCADE`, `user_id` `ON DELETE CASCADE`, `tagged_by_id` `ON DELETE SET NULL`. `game_tag_not_self` stays satisfiable after SET NULL.
- `deleteGame` deletes the `game` row (after its JPA cascades), and the database cascades remove the new rows, because neither entity has a JPA relation to `Game`.
- Audit columns match `AbstractAuditingEntity` / `AbstractTimestampEntity`.
- Placement in V1 comes after both referenced tables.

**Locking**

*Lock order*
- On standalone games every roster writer now takes game → team_instance / participant → stats → tag / self-removal, the same order as `deleteGame`, `updateTeamInstance(s)` and B2a-1's singles score paths.
- Group and league games take no new lock, so DB-I3 and the RSVP order are unchanged.
- `addGuestToTeamInstance` keeps team-only, but it never waits on the game, so it closes no cycle.
- Re-locking the same game in admission and then in the delegate is the same mode in the same transaction, so it is harmless.
- `findWithLockById` in admission is the first `Game` load: the auth row, ownership (lazy `game` proxy) and invitees are projections, so the locked instance is current.

*Stats `FOR SHARE` against removal (DB-I2)*
- Both directions serialize on the game row, and the save's participation reads are fresh JPQL statements taken after the lock (READ COMMITTED).
- Saves still run together.
- A multi-game save takes every share lock in id order before touching any stats row.
- A waiter for an exclusive lock queues on the tuple lock, so a stream of saves cannot starve a removal.
- `deleteGame` and a removal on one game serialize. The loser either finds the row gone (an empty lock result, then not-found) or proceeds normally.

*Lock timeout*
- What the caller sees: after 10 s (Hikari `connection-init-sql`), SQLSTATE 55P03 becomes `PessimisticLockingFailureException`; a deadlock (40P01) becomes the same family.
- No mutation catches either one, so the caller gets a top-level INTERNAL_ERROR and the transaction rolls back with nothing saved.
- PostgreSQL's DETAIL for these errors names process and tuple ids, not user data.

**Check-then-write.** Duplicates, the singles count (vacated rows included, DB-N4) and self-removal are read with JPQL or projection queries after the lock, not from managed collections. Each has the protection it needs:
- the singles duplicate is also stopped by `individual_participant_game_user_uq`;
- a same-team duplicate by `team_instance_members_pkey` (plus `ON CONFLICT DO NOTHING`);
- a repeated tag or self-removal by the primary keys.

Cross-team duplicates, the side count and the re-add refusal cannot be CHECKs, because they span rows. The game lock, which every standalone account writer takes, is the right enforcement. Guests' third singles side is correctly deferred to B2c.

**JPA**

*`Persistable` (DB-N7)*
- `@PostPersist` fires at flush (`GameResultRepositoryTest.isNewFlipsToFalseAfterPersist`), so a second `save` of the same instance before flush is a no-op `persist`. `saveAll` over distinct keys is plain inserts.
- `existsById` on an `@EmbeddedId` is a count with `x.id = :id`, which is supported.

*Bulk deletes*
- `flushAutomatically = true` without `clearAutomatically` is right: no stats, `GameTag` or `GameSelfRemoval` entity is managed in the removal transaction, and the locked `Game` must stay managed.
- No cascade or orphan removal is bypassed.
- Empty-collection guards keep `IN ()` from ever being sent.

*Naming and N+1*
- `findById_GameIdIn` follows the `_` convention. The other new methods are `@Query`.
- The new field resolver is a `@BatchMapping`, so there is no N+1.

**Coverage of the earlier database review**
- DB-I2: D6, plus tests in both directions.
- DB-I3: D4 and D5 lock standalone games only.
- DB-N4: `countByGame_Id` counts vacated rows, with a required mutation.
- DB-N5: D5, and `isRecorded()` read from the locked game in the removal paths.
- DB-N7: D3 (test caveat in finding 4).
- DB-N6 belongs to B1 and B4 and is correctly absent here.
- DB-M7: admission reads are batched per game, and the stats delete is one `@Modifying` delete per table.

**Verdict.** Ready to execute once finding 1 is folded into D15 and D21 (and Task 7's tests). Findings 2 to 8 are one-line plan edits that can be applied by the plan author before dispatch; none needs a design change.

---

## Re-check of the revision

Scope: the revised `plan-B2a-2.md` (1,707 lines), read in its tasks and decisions rather than its Review response table, against the same worktree. Read-only as before: no Gradle run, no database run.

**Result: all 8 earlier findings fixed (finding 5 on standalone games, with the league/group remainder accepted and stated). New: 0 Blocker, 1 Major, 3 Minor.**

### Status of findings 1 to 8

| # | Status | Where in the revised plan |
|---|---|---|
| 1 | Fixed | D25 (`joined = after − before`, flush before `after`), D15 and D21 use `joined`; D12 "the prediction only refuses"; T7 `recordedGame_callerRequestedButNotWritten_rejoinedNotCalled`; T9 `addUsers_overTheDoublesCap_sideSize_noTagNoNotification`; T10 `ownerReAddsAFriendAlreadyOnThatTeam_noErrorNoSecondTag` and the required mutation "pass `added` the requested ids". **Capped formats: I agree with the planner.** Only `TennisFormat` and `PickleballFormat` have a `maxTeamSize` field (verified: no other `*Format.java` declares one). My list named basketball, volleyball and football wrongly and missed tennis. The finding held, because logged doubles is the capped case. |
| 2 | Fixed | D4 roster batch: `lockParentsOf(all)` then `findWithLockByIdInOrderByIdAsc(all)`, unconditional; T2 `updateTeamInstances_locksParentsThenAllGamesInIdOrder`. |
| 3 | Fixed in the waiters | D5 one-id rule (one game → `findWithLockById`, several → ordered finder); waiters name `GameLockSql` constants (T2, T3, T7, T10). The new pinning test for `SINGLE_GAME` cannot pass as written: see finding 9. |
| 4 | Fixed | T5 `save_sameKeyTwice_failsOnThePrimaryKey` (saveAndFlush, clear, constraint name, no read afterwards) and `save_new…_issuesOneInsertAndNoSelect` for `GameTag` and `GameSelfRemoval`; T10 the same key test for `GameAddNotice`. Without `Persistable`, that test fails too (merge would SELECT and UPDATE silently), so it guards the notice entity as well. |
| 5 | Fixed (standalone) | D4: one `findRosterRowsByIdIn(targetTeamIds)` re-read under the game lock; T2 `blockCheck_rosterChangedBeforeTheLock_usesTheLockedRoster` and its required mutation. League and group games keep the pre-lock roster, stated in D4 and "Not in this PR". I accept that: those paths take no game lock, so a re-read would not be stable either. |
| 6 | Fixed | D4 "Recorded is read from the locked game"; T2 `recordedBranch_readsIsRecordedFromTheLockedGame`. The locked `Game` is fresh: before the lock, `UserRosterCommands` reads only projections (`findRosterRowsByIdIn`, `findAuthRowsByIdIn`, `countByGame_Id`), and `GameMember.game` is a lazy proxy, so `findWithLockById` builds the entity from the locked row. |
| 7 | Fixed | D8: `before` for every recorded game of a batch before the first `updateTeamInstanceFields`; skipped for score-only writes; T7 `updateTeamInstances_removeThenAddSameAccountInOneBatch_leftNotCalled`, `updateTeamInstance_scoreOnly_onARecordedGame_readsNothing`, third required mutation. |
| 8 | Fixed | D6 and T3 Files: the no-upgrade sentence is in the `shareLockGames` Javadoc. **I agree the unit guard is not needed.** Verified: nothing in `statistic/` references `GameRepository`, so an upgrade would need a new dependency that review would see. |

### New findings

#### Major

##### 9. `findWithLockById_rendersTheSingleGameFragment` can never pass: Hibernate logs `?`, the waiter constant has `$1`.

**What is wrong.**
- T2 asserts that the statement captured from the `org.hibernate.SQL` log contains `GameLockSql.SINGLE_GAME`, and D5 sets `SINGLE_GAME = "id=$1 for no key update"`.
- `GameRepositoryLockSqlTest` reads Hibernate's log line. That line has JDBC `?` placeholders. Only `pg_stat_activity`, which the waiters read, shows pgjdbc's `$1`.

**Evidence (verified).**
- The last run of the existing test (`playground-backend/build/test-results/test/TEST-…GameRepositoryLockSqlTest.xml`) logged `where g1_0.id=? for no key update of g1_0` and `where g1_0.id in (?,?) order by g1_0.id for no key update of g1_0`.
- `GameRowLockSemanticsIntegrationTest.java:28` (`"id=$1 for no key update"`) works today only because `awaitWaiterOn` matches against `pg_stat_activity` (`GameRowLockGate.java:36-42`).
- The other two constants have no placeholder, so they match both texts.

**Failure scenario.**
- Task 2 Step 4 stays RED.
- The obvious repairs make things worse:
  - `SINGLE_GAME = "id=? for no key update"` makes every `awaitWaiterOn(SINGLE_GAME)` time out.
  - `"for no key update"` matches the ordered finder too, which brings back adversarial 2 and db 3 without any test failing.

**Exact change (T2 test list).**
- Assert `contains(GameLockSql.SINGLE_GAME.replace("$1", "?"))` on the single finder's log line.
- Add `doesNotContain(GameLockSql.GAMES_IN_ID_ORDER)` on that line.
- Add `doesNotContain(GameLockSql.SINGLE_GAME.replace("$1", "?"))` on the ordered finder's line.
- Keep `SINGLE_GAME` as is. The two fragments are then pinned as distinct, which is the point of adversarial 2.

#### Minor

##### 10. D23's second check is not wholly "on the locked state": owner and editor roles come back from the persistence context.

**What is wrong.**
- D23 runs the ownership resolver before the lock. `GameOwnershipResolver.resolve` loads `GameMember` entities (`findWithUserByGame_Id`).
- After the lock, the existing check calls it again in the same persistence context. Hibernate returns the already-managed instances for rows it has seen and does not overwrite their state.
- `transferGameOwnership` changes roles in place (`GameMemberServiceImpl.java:120,133`).

**Scenario (inferred).**
- A transfer commits between the pre-check and the lock.
- The re-check still sees the old owner as OWNER. A deleted editor row does drop out, because its row is no longer returned.
- No wrong answer is reachable today: removal and delete on team instances allow owner and editor alike (`team_instance.yaml:17-23`).
- But D23's claim "checks again on the locked state", and any later owner-only rule, would rest on stale roles.

**Exact change.** Either:
- add to D23: "roles in the second check may be those read before the lock (same persistence context); acceptable while roster actions treat owner and editor alike"; or
- give `GameOwnershipResolver` a scalar query (`select m.user.id as userId, m.role as role from GameMember m where m.game.id = :gameId`), so neither check manages `GameMember` entities.

The first is enough for this plan.

##### 11. The doubles cap (DC14) is not serialized against guest adds.

**What is wrong.**
- D12 reads `findGuestCountsByGameId` under the game lock.
- `addGuestToTeamInstance` takes the parent lock and then the team lock only, never the game lock (`GameParticipantServiceImpl.java:254-273`). The plan keeps it that way (Javadoc exceptions, T2).

**Scenario (inferred).**
- An editor adds an account to a doubles side of {owner} under the game lock and reads guest count 0.
- At the same time another manager adds a guest to that side.
- The side ends with three.
- This adds no new hole: guest adds on recorded doubles are uncapped anyway (deferred to B2c).

**Exact change.** In "Not in this PR", on the B2c doubles-cap-for-guests line, add: "the guest add must take the standalone game lock (`lockStandaloneGames`) before the team lock, so it serializes with D12's cap read."

##### 12. One more FK without an ON DELETE action reachable by deletes: `game_result.forfeit_winner_team_instance_id`.

**What is wrong.** `V1:1620`, `forfeit_winner_team_instance_id BIGINT REFERENCES team_instance(id)`, has no action. Its sibling `game_result_audit.winner_team_instance_id` has `ON DELETE SET NULL`.

**Reachable (inferred, not run).**
- `deleteTeamInstance(s)` on the forfeit winner. Cerbos `team_instance.yaml:17-34` allows delete with no status condition.
- `deleteGame` on a forfeited fixture. `Game` cascades REMOVE to `teamInstances`, so Hibernate deletes `team_instance` rows before the game row. `game_result` is not mapped on `Game`, so the row still references the team and the delete fails with a foreign-key error.
- Forfeits are set only on league fixtures (`LeagueScheduleServiceImpl.java:257-295`). No B2a-2 path reaches this, and recorded games are standalone.

**Rest of the audit (verified).** Every other FK in V1 that points at `game`, `team_instance`, `individual_participant` or a metadata table has an ON DELETE action (grep included FKs split over two lines). Besides the four in DC12, the only other one without an action is `fk_game_location`, which points outward. FKs to `playground_user` without an action are not reachable: there is no account deletion.

**Exact change.** Add it to the score-FK PR, `ON DELETE SET NULL` as the audit table does. That fixes `deleteGame`. Whether a forfeit winner's team may be deleted at all is a product question for that PR, because SET NULL leaves a forfeit with no winner. It is not a B2a-2 task.

### Checked in the revision and found sound

**`game_add_notice` (D22, DC13)**
- Keys:
  - PK `(game_id, user_id)` serves `findUserIdsInGame` (`game_id = ? AND user_id IN …`) and the game-side FK cascade.
  - `game_add_notice_user_idx` serves the user-side FK.
  - Both FKs CASCADE, as `game_tag` does. Naming follows V1.
- Check then insert:
  - Every caller of `added` holds the game row `FOR NO KEY UPDATE` until commit. Recorded implies standalone (`V1:1679-1680` CHECK), and `league_id` and `group_id` are set only at creation (`GameServiceImpl.java:449-451`).
  - Under READ COMMITTED the read after the lock sees a notice committed by the previous holder. Two transactions cannot both insert.
  - League and group adds take no game lock but never reach `added`. `logGame` inserts into a game no one else can see yet.
- Persistable: `saveAll` over a set of distinct ids is plain inserts at flush, and the key test reaches the database.

**One global lock order, checked for cycles against every path that locks more than one of parent, game and team**
- Multi-game lockers, all parents first, then ascending id:
  - `updateTeamInstances` (`:445-449`);
  - `updateIndividualParticipants` (`:641`);
  - `cancelForOwnerArchive` (owner first, then ascending);
  - the stats save (share);
  - the new removal batches and roster admission.
- Single-game paths take parents, then the game:
  - `deleteGame`, `updateGame` and lifecycle.
  - `GameResultService` and `LeagueSchedule` take the game, then `game_result`.
- Team rows come after the game on standalone games once Task 2 lands. Guest adds take the team only. No path takes a parent after a game.
- Admission locking group games is the delegate's existing edge, moved earlier.
- No cycle found.

**D23 pre-lock reads**
- Only projections are read before the lock (`ParticipantAuthRow`, `TeamRosterRow`, `GameAuthRow`), so no `Game`, `TeamInstance` or `IndividualParticipant` entity is reused.
- Game ids derived before the lock are immutable and are guarded by `requireCovers`.
- D10's vacate decision uses the participant loaded after the lock.
- The one exception is roles (finding 10).

**D25**
- `before` is read before the delegate, and the delegate's D8 `before` is read before its first write.
- `left`'s bulk deletes touch stats and tags, not rosters, so they do not disturb `after`.
- Account adds are native inserts, so the explicit `flush()` matters only for roster replacement.
- Cost on recorded adds only: four indexed reads by `game_id`, one PK read of notices, a flush. Planned games pay nothing.

**Block re-read under the lock**
- Stable on standalone games: after Task 2 every account roster writer there holds the game lock. That covers adds through `UserRosterCommands` and `lockTeamInstanceForRosterAction`, removals, replacement and deletes.
- Guest writes do not affect blocks. `LeagueSchedule.setRoster` is league-only.

**`GameLockSql`**
- `GAMES_IN_ID_ORDER` ("id for no key update") matches the ordered finder's `order by g1_0.id for no key update of g1_0` in both the log and `pg_stat_activity`, and not the single finder (`id=?`/`id=$1`).
- `GAMES_SHARE_IN_ID_ORDER` ("id for share") matches `… order by g1_0.id for share of g1_0`.
- Only `SINGLE_GAME` against the log fails (finding 9).

**Verdict.** Ready to execute from the database side once finding 9 is applied to T2's test list (a three-line test edit). Findings 10 and 11 are one-sentence plan notes. Finding 12 belongs to the score-FK PR, not to B2a-2.
