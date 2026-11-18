# A2b-2 plan — database review (persistence, locking, concurrency)

Reviewer seat: `database-reviewer` (PostgreSQL 18, Hibernate 7, Spring `@Transactional`, READ COMMITTED, `lock_timeout` 10 s via Hikari `connection-init-sql`). Skills loaded: `postgres-patterns`, `jpa-patterns`.
Plan: `plan-A2b2.md`. Brief: `.superpowers/sdd/plan-A2b2/planner-brief.md` (R1–R4, R8, R9). Constraints: `plan-A2b1.md` Later 1. Code: worktree `playground-backend-a2b2` at `main` `9a354b5d`.
I re-read the code behind every locking and query fact the plan relies on (F1–F3, F5, F8–F13, F19, F22) instead of taking the F-table on trust. I also read the Spring for GraphQL 2.0.5 sources in the Gradle cache for two test-harness questions. Nothing was run: no Gradle, no tests, no database, no `EXPLAIN`.

## Summary

The lock design is sound. The archive takes locks in this order: league (`FOR NO KEY UPDATE`) → invitation / invite_link (bulk) → games (one `ORDER BY id FOR NO KEY UPDATE`) → seasons (versioned UPDATE at commit). I checked every other writer in the codebase that touches two of those rows, and none takes them in the opposite order. The one inverse pair, `deleteSeason` (season → games), is serialized behind the league lock. Some facts the design rests on:

- The ordered lock really does lock in id order. Hibernate's SQL is pinned by `GameRepositoryLockSqlTest`. The ordering key never changes, and the re-check under the lock covers rows that change while the archive waits for them.
- The result term needs no re-check. Every writer that inserts or deletes `game_result` rows takes the league share lock first.
- No migration is needed.

Two things need changing before Task 3:

- **DB-I1.** The lock-timeout test cannot work as written. `GraphQlTester`'s default response timeout is 5 s, but the archive fails only after the 10 s `lock_timeout`. The client gives up first. If the test then releases the gate, the archive commits.
- **DB-I2.** The race row offered as proof that nothing can deadlock (`startGameInFlight_…`) passes even with an unordered sweep. The pair plan-A2b1 Later 1 named, batch score edits against the sweep, has no integration pin that depends on id order.

No Critical findings. The Minor items correct the wording of two residuals, give the size question an answer that keeps the archive all-or-nothing, add one season-job race in the order the plan leaves out, and tighten two smaller points.

## Critical

None.

## Important

### DB-I1 — The lock-timeout test cannot observe the timeout through the default GraphQL tester; as written it releases the gate into a successful archive

- **Plan:** Task 3, `archive_upcomingGameLockedPastLockTimeout_failsWholly_nothingChanged` ("archive via admin GraphQL on a pool thread → a top-level error within 15 s; then release"). Task 5 adds "the member has no LeagueArchivedNotification" to the same test. D3 "One game held past `lock_timeout`". O-A2b2-5.
- **Evidence:**
  - `GraphQlTester` waits at most 5 s for a response. `spring-graphql-test-2.0.5-sources.jar` → `AbstractGraphQlTesterBuilder.java:68` (`DEFAULT_RESPONSE_DURATION = Duration.ofSeconds(5)`), used by `DefaultGraphQlTester.java:151, 179` (`.block(responseTimeout)`).
  - No test overrides that timeout: `grep -rn responseTimeout src/test` finds nothing. `ArchiveRaceSupport.typename` (`ArchiveRaceSupport.java:118-125`) uses the caller's default tester.
  - The server-side wait is 10 s (`application.yaml:12`). The gate can hold that long: `MAX_HOLD` is 30 s (`GameRowLockGate.java:58`).
- **Why it matters.**
  - At about 5 s the tester throws a client-side timeout, not a GraphQL error. The server request keeps running and is still blocked on the locked select.
  - If the test releases the gate at that point, as the step order says ("then release"), the archive takes the game lock, cancels, and commits. The assertions that follow (league ACTIVE, game SCHEDULED, link not revoked, season ACTIVE, no notification) then fail, or pass or fail depending on timing.
  - Either way the test never sees the rollback it is meant to prove. It also never shows "what a caller sees" (D3, O-A2b2-5).
- **Change (smallest):**
  1. Drive the archive with a tester whose timeout outlasts the lock wait: `admin.tester().mutate().responseTimeout(Duration.ofSeconds(20)).build()`.
  2. Keep the gate held until that call has returned. Only then call `release()`.
  3. Assert the response carries a top-level error and `archiveLeague: null`. Record the classification it shows, expected `INTERNAL_ERROR`.
  4. Also assert that the database holds no outcome of the archive: league ACTIVE, game SCHEDULED, invite link active, season ACTIVE, and no `event_publication` row for `LeagueArchivedEvent`. Then run Task 5's "nobody told" check after `awaitNoIncompletePublications()`.
  5. Optional and cheaper: add a service-level twin that calls `leagueService.archiveLeague` on a pool thread and asserts a `PessimisticLockingFailureException` whose SQLState is `55P03`.

  Add a sentence to the harness Javadoc: "a call expected to wait for `lock_timeout` needs a tester with `responseTimeout` > 10 s".

### DB-I2 — No race row depends on id ordering; the "cannot deadlock" claim against batch score edits is unpinned at integration level

- **Plan:** Task 3, `startGameInFlight_onAnUpcomingGame_archiveWaitsOnTheGame_thenLeavesItInProgress` ("The core writer takes no league lock, so the archive waits on the game and nothing can deadlock"). Review Focus 1. Brief R4 third bullet. plan-A2b1 Later 1 ("it deadlocks against core batch score edits, which lock in id order").
- **Evidence:**
  - `startGame` locks one row (`GameLifecycleServiceImpl.java:72-74`). A single-row writer can never close a cycle with the sweep, so this row passes whether the sweep locks in id order, in `start_date` order, or row by row in any order.
  - The pair that does need ordering is `updateTeamInstances`. It locks a set of games through `findWithLockByIdInOrderByIdAsc` (`GameParticipantServiceImpl.java:419-426`) and takes no league lock.
  - Today ordering is pinned only by two things: the SQL-shape test (`GameRepositoryLockSqlTest.java:59-70`), and T1's unit test that core calls that finder. An integration-level change that keeps the call but feeds it differently would not be caught, for example a per-id `findWithLockById` loop, or a "fast path" bulk update. The plan lists the Task 3 race rows as the deadlock stop gate (D3 "Cost if wrong").
- **Change (smallest):** add one row to `ArchiveCompetitionRaceIntegrationTest`:
  - `batchScoreEditInFlight_acrossTwoUpcomingGames_archiveWaitsHoldingNoGame`. Use two upcoming games, `lo` < `hi` by id.
  - Gate: `new GameRowLockGate(…, lo).hold()`. That is a raw lock on the lower id.
  - Submit admin `updateTeamInstances` touching one team instance of each game. It locks nothing yet and waits on `lo`. Then submit admin `archiveLeague`. Its locked select also waits on `lo`, holding nothing. Use `awaitWaitersOn(<ordered-lock fragment>, 2)`; see DB-M5 for the fragment.
  - Probe before release: `assertGameRowFree(…, hi)`. With id order, `hi` is free. With any other order the archive already holds `hi`, so the probe fails. After release, the batch holds `lo` and wants `hi` while the archive holds `hi` and wants `lo`. That is a `40P01`.
  - After release: the batch edit succeeds, then the archive answers `ArchiveLeagueResponse` with `cancelledGameCount` 2, and no `40P01` appears.
  - Mutation check (f): in `cancelForOwnerArchive`, lock with `findWithLockById` over the ids in descending order. The probe fails, or the run deadlocks.

  Keep `startGameInFlight_…`. It is the right pin for "decides from the locked rows" and for mutation (c). Drop "and nothing can deadlock" from its comment.

## Minor

### DB-M1 — The one log line is written inside the transaction, so a rolled-back archive can log "Cancelled N game(s)"

- **Plan:** Global Constraints "Logging"; D2 ("then logs one `log.info`"); Task 1 Files.
- **Evidence:**
  - `cancelForOwnerArchive` runs `MANDATORY` inside the archive's transaction.
  - After it, the archive still loads and completes seasons (T4) and publishes the event. The commit-time flush then sends the game and season UPDATEs and the publication insert.
  - Each of those can still fail. Season version conflicts are implausible (every season writer is gated), but a commit or publication failure is possible.
  - Nothing else is emitted for a rolled-back archive. The `pushAfterCommit` synchronizations and every Modulith listener run only after commit (`GameEventPublisherImpl.java:43-48`).
- **Change:** either log from an `afterCommit` synchronization registered in the same method (still one log statement), or word it so it is true on rollback: `"Cancelling {} game(s) for an owner archive (commits with it): {}"`. Pick one in Task 1 and say which.

### DB-M2 — Correct two residual descriptions: the reminder window is the sweep's whole hold, and queued league writers can time out rather than answer "archived"

- **Plan:** O-A2b2-1 ("The window is milliseconds"); D3 "While the locks are held: joins and competition writes queue and then answer archived".
- **Evidence:**
  - `remind` reads the game unlocked (`LeagueGameReminderServiceImpl.java:57-63`). Its claim is an insert into `game_reminder_sent` (`GameReminderSentRepository.java:20`). That insert's FK takes `FOR KEY SHARE` on the game, which does not conflict with the sweep's `FOR NO KEY UPDATE` (pinned by `GameRowLockSemanticsIntegrationTest.java:62`).
  - So a reminder never waits on the sweep. The window runs from the archive's id query to its commit, and lasts as long as the locked select waits.
  - A gated writer queued on the league share lock has its own 10 s `lock_timeout`. If the archive is itself waiting on a busy game for most of 10 s, those writers fail with a lock timeout (top-level error), not `LeagueArchivedError`.
- **Change:** reword O-A2b2-1: "window = the archive's hold, typically well under a second; up to ~10 s when a swept game is busy". Add to D3: "a gated write queued for longer than `lock_timeout` behind a slow archive gets a top-level error, retryable, the same class as O-A2b2-5".

### DB-M3 — Size: state the real bounds, and record the bound that keeps the archive all-or-nothing if one is ever needed

- **Plan:** D3 "How long the locks are held", Review Focus 3, Later 13.
- **Evidence:**
  - No `hibernate.jdbc.batch_size` is set (`application.yaml`, `application-*.yaml`). So N cancels are N single-row UPDATE round trips at the commit flush, all while the league row and every swept game are held. `@DynamicUpdate` would allow batching (one column set) if it were ever enabled.
  - The locked select binds one parameter per id. The PostgreSQL wire protocol limits a statement to 65,535 bind parameters, so an archive with that many upcoming games fails outright. It is unrealistic, but the plan says "no cap exists".
  - Entity-per-row against one bulk UPDATE after the ordered lock: at a few hundred rows the difference is tens of milliseconds of hold. At thousands it is about a second. Neither is a reason to give up the FSM and auditing path.
- **Change:**
  - Add the two bounds to D3: N round trips, no batching; 65,535 parameters per statement.
  - Add to Later 13 the shape a bound should take if one is ever needed. Lock in ascending id slices, e.g. 1,000 ids per `findWithLockByIdInOrderByIdAsc` call, inside the same transaction. Slices in ascending order keep the global lock order, and one transaction keeps the archive all-or-nothing. Chunking the transaction, which D3 rightly rejects, is the one that breaks it.
  - Optionally enable `hibernate.jdbc.batch_size` (and `order_updates`) as a separate, app-wide decision.

### DB-M4 — Pin the season job race in the order the plan leaves out (archive first), and record why game → season is safe

- **Plan:** D4, Task 4 (`seasonAutoCompleteInFlight_archiveWaits_thenSucceeds` covers job first only), D3 "season rows".
- **Evidence:**
  - `autoCompleteSeason` loads the season before its share lock (`SeasonServiceImpl.java:221`, lock at `:226`). With the archive first, the job holds a stale ACTIVE instance (version v). It waits on the league, then reads ARCHIVED and returns `false` without writing. The archive has meanwhile committed COMPLETED at version v+1.
  - That ordering is correct today, but only because the archived check comes before any write. No integration test covers this order (`grep autoCompleteSeason src/test` → unit tests only).
  - The archive locks games, then seasons. `deleteSeason` deletes the season and then null-sets its games through the FK (`SET NULL`, `V1:1715`): season, then games, the inverse order. It is safe only because `deleteSeason` takes the league share lock first (`SeasonServiceImpl.java:251`).
- **Change:**
  - Add `archiveInFlight_seasonAutoComplete_waitsOnTheLeague_thenSkips` (holder: `leagueService.archiveLeague`; wait site `LEAGUE_SHARE_LOCK`; waiter: `seasonService.autoCompleteSeason(seasonId, now)` on a pool thread). Assert: it returns `false`, the season is COMPLETED, and after `awaitNoIncompletePublications()` nobody has a `SeasonStatusChangedNotification`.
  - Add one sentence to D3's season bullet: "the archive's game → season order is the inverse of `deleteSeason`'s season → games; it holds because `deleteSeason` is gated by the league share lock (A2b-1)". Add the same line to the `GameRepository` Javadoc's exception list when Task 1 touches that file.

### DB-M5 — `GAMES_IN_ID_ORDER_LOCK = "for no key update"` matches every game lock; give it a fragment only the ordered finder produces

- **Plan:** File map "Shared test fixtures" (`GAMES_IN_ID_ORDER_LOCK`); Task 7 `archiveGroupInFlight_materialize_…` (`waitSite: "for no key update"`).
- **Evidence:**
  - The single-row finder renders `… where g1_0.id=$1 for no key update`. The ordered finder renders `… order by g1_0.id for no key update` (shape pinned, alias and `asc` optional: `GameRepositoryLockSqlTest.java:56, 69`).
  - `awaitWaiterOn` matches on substring (`GameRowLockGate.java:169-180`).
  - With DB-I2's row there are two game-lock waiters, and "for no key update" cannot tell the archive from the batch.
- **Change:**
  - Set `GAMES_IN_ID_ORDER_LOCK = "id for no key update"`. The single finder has `id=$1` before `for`, so it never matches, and no Hibernate alias appears in the fragment.
  - In DB-I2, use `awaitWaitersOn(GAMES_IN_ID_ORDER_LOCK, 2)`. Both waiters use the ordered finder.
  - For Task 7's second row, use `"from game_series"` plus `"for no key update"` as two checks, or keep the generic fragment and note that only one waiter exists there.

### DB-M6 — Preview: skip both queries on an empty allowed set, and say the `not exists` inside `FILTER` is a per-row probe

- **Plan:** Task 6 `LeagueServiceImpl.archivePreviews`; Task 2 `countArchivePreview`.
- **Evidence:**
  - `countArchivePreview` takes `in (:leagueIds)` (native) and `findByLeagueIdInAndStatus` takes a collection. An empty collection in a native `in (...)` is not valid SQL in PostgreSQL. I did not check what Hibernate 7 renders for it.
  - The plan's tests imply the guard (`notAllowedToArchive_…` verifies no repository call) but the Files text does not state it.
  - In the preview, `UPCOMING_WITHOUT_RESULT` sits inside `count(*) filter (where …)` next to a `left join game_result r`. The correlated `not exists` cannot become an anti-join inside a `FILTER`, so it runs as a SubPlan: one `game_result_pkey` probe per league game. That is cheap, and it is the price of sharing the constant (D1).
- **Change:**
  - Task 6 Files: "when `allowed` is empty, return `Map.of()` before either query".
  - Task 2: one line noting the SubPlan, and that `GameResultRepositoryTest` is the first execution of this SQL. No `EXPLAIN` has been run.

## Checked and found sound

1. **The archive's full lock sequence** (F1, D3), from `LeagueServiceImpl.java:223-244` plus the planned additions:
   - **League row, `FOR NO KEY UPDATE`.** Taken by the versioned `saveAndFlush` (`:237`). No unique column changes, and PostgreSQL compares values, so the full-column UPDATE stays NO KEY. All Cerbos calls (`:227-230`) come before it.
   - **Invitation and invite_link rows.** Taken by the bulk JPQL revokes (`InvitationRepository.java:72-82`, `InviteLinkRepository.java:72-81`). Neither clears the persistence context.
   - **The id query takes no lock.** It is native, so Hibernate auto-flushes the whole session first, and nothing is dirty by then.
   - **Game rows.** One `select … where id in (…) order by g1_0.id for no key update` (shape pinned by `GameRepositoryLockSqlTest.java:59-70`). `Game` has only LAZY associations (`Game.java:96-117`), so it is a single-table select and no other table is locked.
   - **Game UPDATEs at commit.** `@DynamicUpdate` (`Game.java:37`) sends `game_status` and the audit columns. No FK column changes, so no RI check runs. The `id` key is unchanged, so the lock stays NO KEY, and child-row FK `KEY SHARE` (team instances, reminder claims) is not blocked.
   - **Season rows.** Locked by their versioned UPDATE at the commit flush. Hibernate flushes in persistence-context order (no `order_updates`), so game UPDATEs come before season UPDATEs.
   - **No triggers** on `game` or `season`, and no CHECK on `game_status` (`V1:102-123, 1390-1409, 1710-1730`).
2. **Pairs checked for opposite order.** None found.
   - **A2b-1 gated league writes.** Report, reportWithScore, confirm, dispute and void (`GameResultServiceImpl.java:138, 161, 257, 314, 371`), and reschedule and forfeit (`LeagueScheduleServiceImpl.java:227, 257`). All take league share → game. Behind the archive they hold nothing.
   - **`createScheduledGame`.** `REQUIRES_NEW` (`:142`), share lock (`:152`) held through the insert, with no outer transaction.
   - **Season, team and player writers.** They take the share lock before any write (`SeasonServiceImpl.java:112, 132, 164, 251`, `LeagueTeamServiceImpl.java:103-207`, `LeaguePlayerServiceImpl.java:98-279`).
   - **Joins.** League share before the invitation lock (`InvitationServiceImpl.java:315-318`). `revokeInvitation` locks the invitation only, with no owner lock.
   - **Core writes that take no league lock.**
     - Single game: `startGame`, `endGame`, finalize and unfinalize, `cancelGame` (`GameLifecycleServiceImpl.java:73-174`), `updateGame` (`GameServiceImpl.java:405`), `deleteGame` (`:459`, cascade after the lock), `updateTeamInstance` (`GameParticipantServiceImpl.java:376`).
     - Batch: `updateTeamInstances` (`:426`), in ascending id order (DB-I2 for the pin).
     - Participant and roster writers lock no game, or only `team_instance` (`:247, 898`), which the archive never touches.
     - The league hooks core calls under a game lock take `game_result` only (`GameResultFinalizationHook.java:41-60`) or no lock (`GameResultScoreEditAuditHook.java:49-68`).
     - No core path takes the league row after a game. Its FK reach to `league` is `KEY SHARE` only, and `game.league_id` is never updated.
   - **Season job.** Each `autoCompleteSeason` call runs in its own transaction: season read → league share → season UPDATE at commit (`SeasonServiceImpl.java:219-237`). Both orders give one outcome (DB-M4).
   - **`deleteSeason`.** Gated → serialized (DB-M4).
   - **Reminder and scheduled jobs.** `PreGameReminderJob` reads and claims under `KEY SHARE`. `InvitationExpirySweepJob` bulk-updates invitations: if the archive waits on rows it holds, the wait is bounded and the archive rolls back whole. `GameSeriesUpcomingNotificationJob` and `StandingRsvpMaterializationJob` lock one series per transaction (`OccurrenceNotificationServiceImpl.java:88-95, 192-194`, `StandingRsvpServiceImpl.java:156-159`). `OrphanLivestreamCleanupJob` and `StaleResourceCleanupJob` touch other tables.
3. **The ordered lock in PostgreSQL.**
   - `LockRows` sits above the `Sort`, so rows are locked in output order.
   - The documented out-of-order caveat needs the sort key to change under the lock. `id` never changes.
   - A row updated while the archive waits is re-fetched at its newest version (EvalPlanQual). `id in (…)` still holds, so core sees the committed state and re-checks SCHEDULED and `start_date > archivedAt`.
   - A row deleted meanwhile is skipped.
   - The locked load is the first `Game` load in the transaction. `archiveLeague` loads only the League, and the ids come from a scalar query.
4. **Lock-timeout failure** (apart from DB-I1's test):
   - `PessimisticLockingFailureException` leaves the `MANDATORY` participant, which marks the shared transaction rollback-only, and then leaves `archiveLeague`. PostgreSQL has already aborted the transaction, so the league, revokes and cancels all roll back.
   - The `LeagueArchivedEvent` is never published (it comes after the sweep), and no `afterCommit` push runs. Nothing is half-done.
5. **The shared predicate (D1).**
   - Status literals match `@Enumerated(STRING)` on a `TEXT NOT NULL` column (`Game.java:66-69`, `V1:104`). `start_date` is `timestamptz NOT NULL` and compared as an absolute instant, so time zones do not matter.
   - An `Instant` bound in a native query has a precedent (`UserIcalTokenRepository.java:27`).
   - "Now" comes from the app clock, after the flush (`LeagueServiceImpl.java:238`). Core re-checks against the same instant. Microsecond rounding of the bound parameter cannot make the SQL select a row that Java then rejects.
   - The `not exists` on `game_result.id` (PK = FK to `game`, `V1:1652-1653`) is the PD-1 term. Every insert or delete of a `game_result` row takes the league share lock first (`GameResultServiceImpl.java:245, 301, 358, 405`, `LeagueScheduleServiceImpl.java:301`). Core only clears a confirmation (`GameResultFinalizationHook.java:56-58`), and `deleteGame`'s cascade removes the game too. So the term needs no re-check under the lock.
   - **Index support.** The id query uses the partial index `game_league_start_idx (league_id, start_date) WHERE league_id IS NOT NULL` (`V1:1726`); `league_id = $1` implies the predicate. The preview uses the same index or `game_league_season_idx`. The group query (Task 7) uses `game_group_start_idx` (`V1:1727`). Seasons use `season_league_idx` (`V1:1408`). No `EXPLAIN` was run.
   - **Preview vs sweep.** They can disagree only through time passing or a row changing between the two reads. The constant is shared, and core's re-check is the same two terms in Java.
6. **Seasons.** All ACTIVE seasons are loaded after the flush, and nobody else can change them while the archive holds the league (every season writer is gated). So their versioned UPDATEs cannot fail. Task 4's mutation (b) does bite: a pre-flush load leaves version v in memory against v+1 in the database, and the commit throws.
7. **Groups (Task 7).**
   - Order: group (`NO KEY UPDATE`) → series (`findByGroupIdAndStatusOrderByIdAsc`, `GameSeriesRepository.java:28-29`) → invitations / links → games (id order).
   - **Materialization:** series lock (`SeriesAccess.java:39-45, 86`) → game insert. Its FK `KEY SHARE` on `casual_group` is compatible with the archive's group lock.
   - **Withdraw, RSVP and standing RSVP:** series first (`OccurrenceRsvpServiceImpl.java:207, 359`, `StandingRsvpServiceImpl.java:111, 140`).
   - **Departure cleanup:** the same ordered series lock, with no group lock (`GroupMembershipServiceImpl.java:131-163`, `OccurrenceRsvpServiceImpl.java:260-306`). Whoever locks the lowest series first excludes the other.
   - **Series admin writes:** series first (`GameSeriesServiceImpl.java:303, 424`). The notification and standing jobs lock one series per transaction.
   - **Core writes on group games:** game rows only.
   - No cycle. Both race rows wait where they say: the materializer takes no group lock (`GameFromSeriesServiceImpl.java:98-128`), and mutation (a) moves the archive's wait to the commit-time series UPDATE.
8. **Race rows, other than DB-I1 and DB-I2.**
   - `scheduleInFlight_…`: the season `FOR UPDATE` holder blocks W1's FK `KEY SHARE` at the INSERT while W1 holds its share lock. W2 is transitively behind the holder (`GameRowLockGate.java:44-55`). Mutation (a) bites.
   - `rescheduleInFlight_intoTheFuture_…` and `reportInFlight_onAnUpcomingGame_…`: mutation (a) bites, and mutation (d) bites for the report row.
   - `archiveInFlight_reschedule…`: the wait site discriminates, because reschedule takes the league before the game (`LeagueScheduleServiceImpl.java:227-236`) and checks archived before status.
   - `seasonAutoCompleteInFlight_…`: mutation (b) bites.
   - Bounds: `awaitWaiterOn` 8 s < `lock_timeout` 10 s. Holders stay within `MAX_HOLD` 30 s. One caution: W1 in `scheduleInFlight_…` waits on the FK through two `awaitWaiterOn` calls, so its GraphQL call must finish within the tester's 5 s. It does in the normal path.
   - The A2b-1 fixtures' past games keep their probes valid. The archive holder now also completes the season, which changes no waiter's answer: no league writer checks season status (`LeagueTeamServiceImpl.java:97-113`, `LeagueScheduleServiceImpl.java:155-163`).
9. **No migration.**
   - `notification.template` is `TEXT NOT NULL`, with no CHECK and no enum type in V1 (`V1:432-448`). The only template CHECK is on `game_series_occurrence_notification_sent` (`V1:1702-1703`), which this plan does not use.
   - Preferences hold only `notifications_enabled` (`V1:328-345`).
   - A second listener on `LeagueArchivedEvent` adds one `event_publication` row per archive, with no schema change.
   - No new index is needed (item 5).

## Questions I could not settle from the code

1. **O-A2b2-4 (shared persistence context).** I could not verify this at runtime. With `spring.threads.virtual.enabled: true` (`application.yaml:22-24`), Spring Boot gives the GraphQL controller configurer the application task executor (`spring-boot-graphql-4.1.1` `GraphQlAutoConfiguration.java:156-161`). Spring for GraphQL then runs blocking controller methods on it (`AnnotatedControllerDetectionSupport.java:98-99, 344-347`). If that holds here, each mutation field runs off the servlet thread. Open-in-view's thread-bound EntityManager would then not be shared, and the residual would not arise. A one-off check would settle it: log `TransactionSynchronizationManager.hasResource(emf)` in a mutation.
2. **`EXPLAIN`.** None was run. I expect the id query to range-scan `game_league_start_idx` and the preview to read each league's games through a league index, with a SubPlan per row (DB-M6).
3. **Whether PostgreSQL 18 accepts the correlated `not exists` inside `count(*) filter (where …)`.** I believe it does: subqueries are allowed in `FILTER`, only aggregates are not. Task 2's repository test is the first execution.
4. **What Hibernate 7 renders for an empty collection** in a native `in (:ids)`. DB-M6's guard makes the answer irrelevant.

## Verdict

**Ready with changes.** Fix the lock-timeout test's client timeout and its release order (DB-I1). Add the one race row that depends on id order (DB-I2). The Minor items are a log-wording or placement choice, three text corrections, one more season race row, and a narrower wait-site fragment.
