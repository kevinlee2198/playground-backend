# 0107 Backend A2b-2 + Client W-A2b-2: Archiving a League Closes the Books — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

> **No DB change.** Nothing here needs a V1 edit. `notification.template` is `TEXT NOT NULL` with no CHECK (F13), and every query this plan adds runs on existing columns and indexes. The PR says **"No DB change"**. If a task finds it needs one, it stops and reports BLOCKED (O-A2b2-0).

**Goal:** Archiving a league settles everything still open at that moment.
- Upcoming games are cancelled, including one whose result was reported early (that report stays on the cancelled game, unconfirmed). Players get no message per game.
- Every member gets one "this league was archived" notification. It records how many upcoming games were cancelled. **In today's app it appears as the generic "You have a new notification", with no link: its wording ships with the league screens (Later 2).**
- A season still running is marked completed, without a separate "season completed" notification.
- Results reported but not confirmed stay unconfirmed and do not count. Past games never reported stay as they are.
- Before archiving, an admin can ask what the archive would do: how many upcoming games it would cancel, how many results are waiting for confirmation, how many past games have no result, and how many seasons are still running. The app has no archive screen yet, so nobody sees this until one is built.
- Archiving a group cancels its upcoming group games too (Task 7). **The product owner said yes on 2026-11-16, so Task 7 is in this PR, as the last implementation task.** Wherever this plan says Task 7 waits for the product owner's yes, that yes has been given; the "without Task 7" counts and wording no longer apply. Group members still get no notification (Q1); a "group archived" notification is the follow-up in Later 12.
- W-A2b-2 syncs the schema.

**Architecture:**
- **One silent cancel, in core.** `GameLifecycleService` gains an internal `cancelForOwnerArchive(gameIds, archivedAt, actorId)`, like `finalizeForConfirmedResult` (no controller, no authorization). It locks the games in id order with the existing `findWithLockByIdInOrderByIdAsc`. It decides from the locked rows (still SCHEDULED, still starting after the archive), applies the same state change as `cancelGame` (shared private method), and pushes `GameCancelledEvent` to open game pages after commit. It publishes **no application event**, so the per-game `GAME_CANCELLED` fan-out never runs (D2). `GameEventPublisher` gains `pushAfterCommit`, the sink half of `publishAfterCommit`.
- **The archive drives it.** `LeagueServiceImpl.archiveLeague` keeps its order (authorize → flush the league row → revokes). It then reads the ids to cancel with one scalar query, hands them to core, completes the ACTIVE seasons, and publishes `LeagueArchivedEvent` with the cancelled count. Lock order: **league → (invitation, invite_link) → games in id order → seasons** (D3). No gated method, no `OwnerArchiveGate` call, no `REQUIRES_NEW`.
- **One predicate, two readers.** Two SQL constants in `GameResultRepository`: `UPCOMING` (SCHEDULED, starting after now) and `ARCHIVE_CANCELS` (what the archive cancels; today `= UPCOMING`, the PD-1 switch point). The archive's id query and the preview's count query both use `ARCHIVE_CANCELS`, and the preview's buckets are disjoint by construction under either PD-1 answer (D1, D6).
- **One notification.** New `LEAGUE_ARCHIVED` template, sent after commit by `LeagueNotificationFanoutListener` to current members minus the archiving admin (D5).
- **A read for the preview.** `League.archivePreview` (nullable, admin-only) returns four counts. It is unlocked and advisory (D6).
- **Groups last, gated on the product owner.** `archiveGroup` would lock its series in id order (existing finder), then cancel its upcoming games through the same core method (D9, Task 7). **Task 7 is NOT to be implemented without the product owner's explicit yes.** Lines that exist only for Task 7 are marked **[T7]**.

**Tech Stack:** Java 25, Spring Boot 4.1.1, Spring GraphQL, Spring Modulith 2.0.3, Spring Data JPA / Hibernate 7, PostgreSQL 18, Cerbos 0.50, JUnit 5 + Mockito + AssertJ. Client: Next.js 16, Vitest, Playwright.

**Spec and sources:**
- `a2-product-recommendations.md` decision 4 ("Before archiving", "At the moment of archive", option B) and "Other things noticed". The product owner's calls of 2026-11-14 and the controller's provisional defaults are recorded in `.superpowers/sdd/plan-A2b2/progress.md`.
- The controller's rulings R1–R11 and PD-1…PD-3 in `.superpowers/sdd/plan-A2b2/planner-brief.md`.
- Code map `.superpowers/sdd/plan-A2b2/inventory-a2b.md` (backend `ba2b95a2`; a guide only: every line this plan relies on is re-verified below).
- Binding constraints: plan-A2b1 "Later" item 1 (cancel in id order, no `REQUIRES_NEW` or gated method, ungated internal methods, seasons loaded after the flush, revisit the past-game race fixtures).
- Line numbers: backend `9a354b5d`, client `6c2f291`. If a range has moved, locate the code by name.

**Path prefixes:** `J:` = `src/main/java/com/wilton/playground/`, `T:` = `src/test/java/com/wilton/playground/`, `G:` = `src/main/resources/graphql/`, `P:` = `cerbos/policies/`, `V1:` = `src/main/resources/db/migration/V1__initial_schema.sql`, `W:` = client repo root.

## Global Constraints

- **Branches.** Backend: worktree `/home/kevinlee/workspace/playground/playground-backend-a2b2`, branch `feature/0107-a2b2-archive-closes-books` from `main` @ `9a354b5d`. Client: `0107-archived-write-freeze/w-a2b2` from client `main` (currently `6c2f291`; see W-A2b-2 for W-A2b-1's state).
- **Logs** go under `.superpowers/sdd/plan-A2b2/`. Any implementer-rules file the controller issues for this plan binds every backend task.
- **TDD.** Write the failing test first and watch it fail; the report states the RED result. A test that passes before the change is a *guard*, and its run is recorded. **RED compiles only with the signature changes:** where a constructor or return type changes (`LeagueServiceImpl`, `GroupServiceImpl` **[T7]**, `LeagueService.archiveLeague`, `LeagueArchivedEvent`, `ArchiveLeagueResponseGraphQLDto`), the RED step makes that change with the old behaviour (new parameters unused, the count 0), so the tests compile and fail on behaviour.
- **Editing.** Use Edit/Write for source; no `sed -i`, heredocs, scripts or redirection into source. Never `git stash`.
- **Logging.** Exactly one new log statement: `log.info("Cancelling {} game(s) for an owner archive; this commits or rolls back with it", count)` in `GameLifecycleServiceImpl.cancelForOwnerArchive`. Count only, no ids, no names. It is written inside the transaction, so its text stays true if the archive rolls back (DB-M1). Nothing else logs.
- **No migration, no Cerbos edit** (D8). `git diff main -- cerbos/policies src/main/resources/db` stays empty. The preview reuses the `league` `archive` action (`P:league.yaml:51-57`).
- **Module edges unchanged.** `league` calls `core :: service` and `core :: repository`, which `J:league/package-info.java` already allows. `core` gains no dependency. `J:league/package-info.java` and `J:core/package-info.java` are untouched.
- **Locks.** No new lock statement. Games are locked only through the existing `GameRepository.findWithLockByIdInOrderByIdAsc`, and group series only through the existing `GameSeriesRepository.findByGroupIdAndStatusOrderByIdAsc` **[T7]**. No bulk UPDATE of `game`, no `@Modifying`, no `@Lock`, no `FOR UPDATE`/`for share`, no `isolation =`, no `REQUIRES_NEW`. Exactly one `@Transactional(propagation = Propagation.MANDATORY)` is added (`cancelForOwnerArchive`).
- **Ungated internals only (R3).** The archive transaction calls no `OwnerArchiveGate` method and no gated entry point: never `cancelGame`, `setSeasonStatus`, `rescheduleGame`, or any league mutation service method. It loads seasons only after the league flush. The ids it hands to core come from a scalar query, so no `Game` is managed before core's locked load.
- **Git.** Stage explicit paths; never `.claudedoc/`. One commit per task: `git commit -m "<subject>" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"` (use the attribution line the session gives, if it differs). PR bodies never link `.claudedoc` and end with `🤖 Generated with [Claude Code](https://claude.com/claude-code)`. "Deployed" means merged to `main` and pulled.
- **Backend `CLAUDE.md`.** `@Autowired` constructors; no wildcard imports or inline FQNs. Unit tests use `MockitoAnnotations.openMocks(this)`, `@Nested` and AssertJ. Controller tests extend `AbstractGraphQlTest`. Integration tests extend `AbstractIntegrationTest` with real Cerbos. Repository tests extend `AbstractDataJpaTest`. `@Query` only where a derived query cannot express it: here a scalar id list, a native `not exists`, and a grouped `count(*) filter`.
- **Client.** Vitest and the existing helpers only. Capture test output to a file. Run bare `npx playwright test` once before ready.
- **Merge order: not lockstep.** A2b-2 merges, `../playground-backend` is pulled to `main`, then W-A2b-2 runs. The unmodified client keeps working against the new backend (W-A2b-2 table).

## Decisions

**D1: What "upcoming" means, and what the archive leaves alone (R1, PD-1).**
- **The predicate**, evaluated once with the archive's single instant `now` (`LeagueServiceImpl.java:238`, taken after the league flush): `g.league_id = :leagueId and ` + `ARCHIVE_CANCELS`, where
  - `UPCOMING = "g.game_status = 'SCHEDULED' and g.start_date > :now"`, and
  - `ARCHIVE_CANCELS = UPCOMING` (PD-1 ruling: an upcoming game is cancelled whether or not a result was reported on it).
- **Why these terms.**
  - `SCHEDULED` is the only status `CANCEL` is legal from (`GameStatus.java:6-17`; the other five throw).
  - `start_date > now` is "has not started by the clock". `start_date` is `NOT NULL` (`V1:108`).
- **What PD-1 now cancels (verified, F26).**
  - A future SCHEDULED game can carry a reported result: report checks status, never `startDate` (`GameResultStateRules.java:16-19`; `GameResultServiceImpl.java:136-156`, `requireReportable` `:434-448`), and `reportWithScore` writes the score itself (`:216`).
  - **Such a result is never confirmed.** The only writers of a non-null `confirmed_at` are confirm and forfeit. Confirm finalizes the game in the same transaction (`GameResultServiceImpl.java:299-302` → `finalizeForConfirmedResult`, SCHEDULED → FINALIZED, `GameStatus.java:11`). Forfeit moves the game to FORFEITED with its confirmed row (`LeagueScheduleServiceImpl.java:287-299`). No transition leads back to SCHEDULED (`GameStatus.java:5-62`). No bulk or native write touches `game` or `game_result`. So the sweep never cancels a game whose result counts in standings.
  - **What happens to its result row: nothing.** The row stays, unconfirmed, on the CANCELLED game. That state is already reachable today (report, then a hand `cancelGame`). It never counts in standings (F7), and it can no longer be confirmed, disputed or re-reported (`requireReportable` refuses CANCELLED, `:436-437`). Task 3a pins it.
- **Left alone, on purpose:**
  - IN_PROGRESS (in progress), COMPLETE, FINALIZED and FORFEITED (played; a FINALIZED or FORFEITED game can start in the future when its result was confirmed or forfeited early, F8), and CANCELLED (already cancelled).
  - **A SCHEDULED game whose start time has passed but that was never started** stays SCHEDULED. The product shows it as "No result" (PO-A2b2-3). It is never reminded again: the reminder window is `(now, now + 2 h]` (`LeagueGameReminderServiceImpl.java:47-53`).
- **PD-1 switch point:** the one constant `GameResultRepository.ARCHIVE_CANCELS`. To keep upcoming games that have a reported result, set it to `UPCOMING + " and not exists (select 1 from game_result pending where pending.id = g.id)"`. The preview needs no edit (its buckets are written against `ARCHIVE_CANCELS`, D6), and the SDL states PD-1 only once, in `archiveLeague`'s doc. The full flip set is in PO-A2b2-7.
- **Under the lock, core re-checks the two core-visible terms** (`SCHEDULED`, `start_date > archivedAt`) on the locked rows. It skips, never fails, a game that changed after the id query: an ungated core `startGame`, `updateGame`, `cancelGame` or `deleteGame` (A2b-3 territory). Under today's ruling these are all of `ARCHIVE_CANCELS`'s terms.
- **If PD-1 is ever flipped back, the result term needs no re-check.** After the league flush, every writer that inserts or deletes `game_result` rows is either committed or blocked: report, confirm, dispute, void and forfeit all take the league share lock first (A2b-1 D3). Core never creates a row: `GameResultFinalizationHook` only clears a confirmation on a FINALIZED game (`GameResultFinalizationHook.java:41-60`).
- **Cost if wrong:** one SQL constant and the tests in PO-A2b2-7's flip set.

**D2: The silent cancel (R2): reuse cancel's state change, suppress its application event.**
- **Shape** (`J:core/service/GameLifecycleService.java`, after `cancelGame` `:40`):
  `List<Long> cancelForOwnerArchive(Collection<Long> gameIds, Instant archivedAt, Long actorId)`, `@Transactional(propagation = Propagation.MANDATORY)`.
  - Empty input: returns `List.of()` and locks nothing (`findWithLockByIdInOrderByIdAsc` wants a non-empty collection, `GameRepository.java:46-51`).
  - For each locked game, in id order, that is SCHEDULED and starts after `archivedAt`, it calls `applyCancel(game)` and then `gameEventPublisher.pushAfterCommit(new GameCancelledEvent(id, leagueId, groupId, actorId, null, archivedAt))`.
  - It returns the cancelled ids in ascending order, then logs one `log.info`.
- **`applyCancel(Game)`** (private, new): `game.setGameStatus(game.getGameStatus().next(GameLifecycleEvent.CANCEL)); return gameRepository.save(game);`. `cancelGame` `:190-191` calls it too, so the state change exists once.
- **`GameEventPublisher.pushAfterCommit(GameSubscriptionEvent)`** (new; name kept, DS-M6): registers the after-commit sink push that `publishAfterCommit` registers today (`GameEventPublisherImpl.java:41-49`). Its Javadoc: `The after-commit half of publishAfterCommit: pushes to the same sink as publish once the transaction commits, and publishes no application event, so no listener runs.` `publishAfterCommit` becomes `applicationEventPublisher.publishEvent(event); pushAfterCommit(event);`, and its Javadoc (`GameEventPublisher.java:11-16`) says so (DS-M5). Behaviour unchanged.
- **`GameCancelledEvent`'s Javadoc** (`GameCancelledEvent.java:5-8`) gains (DS-M5): `An owner archive's cancels are pushed without the application event (GameEventPublisher.pushAfterCommit), so they notify nobody per game.`
- **Why `MANDATORY`.** The games must be locked inside the archive's transaction, after its league flush. Run alone, the method would release its locks at once. This matches `lockArchivedForShare`'s reason (`LeagueRepository.java:57-66`).
- **Why no authorization.** It is an internal step of an archive that already authorised the caller on the owner (`archive` action), like `finalizeForConfirmedResult` (`GameLifecycleService.java:16-21`). The Javadoc says "no controller exposes this" and names the one legitimate precondition (DS-M7): `The caller holds the owner row lock and has authorised archive on the owner.` The ready gate greps that no controller calls it. It is the first such method that can change many games at once, but today only `league` sees `core :: service`, so its exposure equals the precedent's.
- **Why not reuse `cancelGame`.** It authorises per game against Cerbos (`:175-188`), and it publishes the application event that drives the per-game notification (`:192-193` → `LeagueNotificationFanoutListener.java:177-190`).
- **Rejected:**
  - A flag on `GameCancelledEvent` that the listener honours. It writes N `event_publication` rows and runs N async listeners that do nothing, and the suppression would live in a different module from the cancel.
  - A bulk `UPDATE` after the ordered lock. The state change would be hand-encoded, auditing skipped, a `@Modifying` added on `Game`, and the managed instances just loaded by the lock would go stale.
- **Cost if wrong:** one method and one publisher method.

**What the existing cancel path does, and what the sweep does with it (R2):**

| # | `cancelGame` step (`GameLifecycleServiceImpl.java`) | Sweep | Why |
|---|---|---|---|
| 1 | `findWithLockById` `:174` | **does it**, as one `findWithLockByIdInOrderByIdAsc` | id order (R3) |
| 2 | `isReadable` → `GameNotFoundException` `:175-178` | **suppresses** | internal; the archive authorised the owner |
| 3 | Cerbos `CANCEL` with `managerEnricher` `:179-188` | **suppresses** | same |
| 4 | FSM `next(CANCEL)` `:190` | **does it** (`applyCancel`) | one state change, shared |
| 5 | `save` `:191` (auditing: `last_modified_*`, `@DynamicUpdate` sends `game_status` only) | **does it** (`applyCancel`) | same |
| 6 | `GameCancelledEvent` application event → `LeagueNotificationFanoutListener.on(GameCancelledEvent)` → `GAME_CANCELLED` to rosters `:192-193` | **suppresses** | PO: one archive notification instead (D5) |
| 7 | after-commit push to the per-game `gameEvents` sink `:192-193` via `GameEventPublisherImpl.java:43-48` | **does it** (`pushAfterCommit`) | open game pages must show the cancel |
| 8 | `log.info("Game {} cancelled")` `:194` | **replaced** by one summary line (count only, worded to stay true on rollback) | one line per archive (DB-M1) |
| — | reminders: none registered; jobs poll `game_status = SCHEDULED` (F5) | n/a: a cancelled game drops out by itself | |
| — | calendar feeds: read live rows, `Cancelled: ` + `STATUS:CANCELLED` (F6) | n/a: correct after commit | |
| — | standings: count only FORFEITED or confirmed (F7) | n/a | |
| — | chat or system messages, hooks into other modules, `game_reminder_sent`: none on cancel (F4) | n/a | |

**D3: Locks of the archive transaction, in order (R3).**

1. **`league` row**, `FOR NO KEY UPDATE`, through the versioned `update league … where id=? and version=?` of `saveAndFlush` (`LeagueServiceImpl.java:234-237`). It waits for share holders (joins, competition writes, the season job) and for `updateLeague`. All Cerbos round trips (`:227-230`) happen before it.
2. **`invitation` rows** (bulk revoke `:239-240`) and **`invite_link` rows** (`:241`), unchanged from A2a.
3. **No lock:** the scalar id query (`findIdsToCancelAtArchive`, D1). Under READ COMMITTED it sees every league-side write that committed before step 1 returned.
4. **`game` rows**, `FOR NO KEY UPDATE`, in ascending id order: one `select … where id in (…) order by id for no key update` (`GameRepository.java:46-51`). Core then UPDATEs `game_status` on the cancelled ones at flush. The rows are already held, so the UPDATEs take no new lock.
5. **`season` rows**, after the sweep: a plain `findByLeagueIdAndStatus(leagueId, ACTIVE)` (`SeasonRepository.java:17`), then each season's versioned UPDATE at the commit flush (`FOR NO KEY UPDATE`).
6. **Commit.** Then, outside every lock: the `gameEvents` pushes, and the Modulith listeners (`event_publication`, `V1:1009`) for chat read-only and the archive notification.

- **Why this cannot deadlock.**
  - **League-side writers** take the league lock first (A2b-1 D3). Behind step 1 they wait holding nothing. Ahead of it they finish before step 3.
  - **Core game writers** take only game rows and never the league row: score edits, `updateGame`, `startGame`, `cancelGame`, rosters. A single-game writer holds one row and waits on nothing the archive holds. Batch score edits lock in ascending id order (`GameParticipantServiceImpl.java:419-426`), as step 4 does.
  - **`season` rows** are written only by gated season writers and by `autoCompleteSeason`, all of which take the league share lock first (`SeasonServiceImpl.java:132, 164, 226, 251`; `createSeason` `:112` inserts a new row only). FK checks from game and team inserts take `FOR KEY SHARE`, which does not conflict with step 5's `FOR NO KEY UPDATE`. **The archive's game → season order is the inverse of `deleteSeason`'s season → games** (the FK `SET NULL`, `V1:1715`). It holds because `deleteSeason` takes the league share lock first (A2b-1, `SeasonServiceImpl.java:251`). Task 1 adds the same sentence to `GameRepository`'s Javadoc exception list (DB-M4).
  - **[T7] Group sweep:** group row → series in id order → games in id order. A materializer holds a series row and inserts a game. Its group FK check takes `FOR KEY SHARE`, compatible with the group's `FOR NO KEY UPDATE`.
- **How long the locks are held.** Step 1 to commit is steps 2–5, with no Cerbos call.
  - **No cap exists** on a league's games. `createScheduledGames` caps a batch at 50 (`LeagueScheduleService.java:34`), but batches are unbounded. A 10-team double round robin is 90 games; a 20-week season of 5 games a week is 100.
  - **Typical:** a few hundred future games means one locked select plus a few hundred single-row UPDATEs. That is estimated at under 0.5 s; not measured (Review Focus 3).
  - **Two real bounds (DB-M3).** No `hibernate.jdbc.batch_size` is set, so N cancels are N single-row UPDATE round trips at the commit flush, all while the league row and every swept game are held. The locked select binds one parameter per id, and the PostgreSQL wire protocol allows at most 65,535 bind parameters per statement, so an archive with that many upcoming games would fail outright (unrealistic; Later 13 records the bound's shape if one is ever needed).
  - **Worst case:** `lock_timeout` (10 s, `application.yaml:9-12`) applies to each lock wait separately. So a step-4 select blocked by k long-held games can wait up to k × 10 s, and in practice it fails at the first.
  - **While the locks are held:** joins and competition writes queue and then answer archived, which is what they would answer anyway. Readers are not blocked (MVCC). **But a gated write queued behind a slow archive for longer than its own `lock_timeout`** (the archive itself waiting most of 10 s on a busy game) gets a top-level lock-timeout error, retryable, the same class as O-A2b2-5 (DB-M2).
  - **Not chunked.** Chunking the transaction would mean a partial archive.
- **One game held past `lock_timeout`** (R3 default). The locked select throws `PessimisticLockingFailureException` (`GameRepository.java:36-39`). The whole archive rolls back: the league stays ACTIVE, nothing is revoked, cancelled or completed, and nobody is notified, because the listeners run only after commit. The admin gets a top-level `INTERNAL_ERROR` (no handler in `GraphQLExceptionAdvice`, as A2b-1 O-A2b1-6), and a retry works. Task 3b pins it.
- **Rejected.**
  - Locking games before the league: it inverts A2a/A2b-1's owner-first order.
  - A bulk UPDATE in index order: it deadlocks against batch score edits (plan-A2b1 Later 1).
  - Doing the sweep in a `REQUIRES_NEW`: its game locks would commit before the league's.
  - Chunking the transaction.
- **Cost if wrong:** a deadlock or a stuck archive; the race tests in Task 3b are the stop gate.

**D4: Seasons (PD-3).**
- **The step.** After the sweep, every ACTIVE season of the league becomes COMPLETED, through `SeasonRepository` and dirty checking (the versioned UPDATE at commit). No `SeasonStatusChangedEvent` is published, so no `SEASON_STATUS_CHANGED` notification goes out (`LeagueNotificationFanoutListener.java:139-151`).
- **Draft or upcoming seasons do not exist.** `SeasonStatus` is ACTIVE or COMPLETED only, and `createSeason` always creates ACTIVE (`SeasonServiceImpl.java:119`). A season whose `startDate` is still in the future is therefore ACTIVE too. **Recommendation, the default:** complete it as well. Otherwise `League.currentSeason`, which is the newest ACTIVE season (`SeasonController.java:189-207`), would point forever at a season that will never be played.
- **Why after the flush.** A concurrent `autoCompleteSeason` holds the league share lock while it completes a season (`SeasonServiceImpl.java:226-235`). Behind it, the archive's flush waits, then reads the season already COMPLETED and leaves it. Loaded before the flush, the stale ACTIVE entity would fail its version check at commit, and the archive would fail. Task 4 pins this.
- **The other order (DB-M4).** With the archive first, the job has loaded the season unlocked (`SeasonServiceImpl.java:221`), waits on the league share lock (`:226`), then reads ARCHIVED and returns `false` without writing. Its stale instance is never flushed, so it never meets the archive's version v+1. That holds only because the archived check comes before any write; Task 4 pins this order too. *Found in Task 4 (mutation d):* with the check moved after `season.setStatus(COMPLETED)`, the job does not merely write stale data, it deadlocks (`40P01`): Hibernate flushes the dirty season before the job's native `for share` on the league, so the job holds the season row while it waits on the league the archive holds, and the archive then wants that season. So A2b-1's "archived check before any write" in `autoCompleteSeason` is what keeps this order deadlock-free.
- **PD-3 switch point:** the one call `completeActiveSeasons(leagueId)` in `archiveLeague`. Delete the call to leave seasons as they are, or publish the event inside it to notify.
- **PD-3 flip set** (Task 4 review, T4-M3). The call is where the behaviour changes; these change with it.
  - *Leave seasons active:* the method, and the `seasonRepository` field and constructor parameter, become dead and go too. Two SDL sentences become untrue (the `COMPLETED` line in `season.graphqls`, and the `archiveLeague` sentence). Five tests flip: `archive_completesActiveSeasonsAfterTheFlush_publishesNoSeasonEvent`, `archive_completesEveryActiveSeason_andNobodyGetsASeasonNotification`, `archiveInFlight_seasonAutoComplete_waitsOnTheLeague_thenSkips`, and the two F21 tests.
  - *Notify:* one `SeasonStatusChangedEvent` per season. The Javadoc's "Quietly" and the SDL's "(no season notification then)" become untrue, and the tests that assert no season notification flip. The actor is a choice: with a null actor the archiving admin is notified too (the fan-out drops only a non-null actor), unlike `setSeasonStatus`; leaving the admin out means passing the principal's id into the method.
- **Cost if wrong:** one private method, plus the flip set above.

**D5: The notification (R7, PD-2).**
- **Template `LEAGUE_ARCHIVED`.** Tokens: `leagueId`, `actorId` (the archiving admin, via `withActor`), and `cancelledGameCount`.
- **The count is cheap and correct.** It is the size of the id list core returns, and that list is committed atomically with the archive. It is league-wide, not per member.
- **Recipients:** `NotificationRecipients.leagueMembers(leagueId)`, active memberships only (`NotificationRecipients.java:75-79`), minus the actor (`LeagueNotificationFanoutListener.java:303-320`).
- **So these people get nothing:** members who left, placeholders (not users), invitees (not members; their invitations are revoked), org admins who are not members, and the archiving admin.
- **Captains whose result is frozen get nothing extra** (PO).
- **Sent after commit.** `LeagueArchivedEvent` is published inside the transaction, as today (`LeagueServiceImpl.java:242`). The new handler is an `@ApplicationModuleListener` (after commit, async, own transaction, like every fan-out handler). A rolled-back archive therefore notifies nobody. `NotificationEventListener.onCreateNotification` saves the notifications and pushes them (`NotificationEventListener.java:31-42`).
- **SDL** (`G:league/notification.graphqls`, after `LeagueMemberRemovedNotification` `:83-92`):
  ```graphql
  """A league you are a member of was archived and is now read-only. cancelledGameCount says how many of its upcoming games the archive cancelled."""
  type LeagueArchivedNotification implements Notification & Node {
    id: ID!
    isRead: Boolean!
    createdDate: DateTime!
    """The league. Null once you can no longer read it (e.g. you left an UNLISTED league)."""
    league: League
    leagueName: String!
    """The admin who archived it. Null when you can no longer see that user."""
    archivedBy: User
    """How many upcoming games the archive cancelled, league-wide. 0 when there were none."""
    cancelledGameCount: Int!
  }
  ```
  - **`archivedBy` is never null for lack of an actor:** `archiveLeague` always has a principal (`LeagueServiceImpl.java:225-242`). It is null when `BatchUserResolver` hides that user from the viewer (`J:league/competition/controller/BatchUserResolver.java:38-52`) (DS-M5).
  - **No `#N` number** (DS-M5). The file's numbered types follow requirements §8, which ends at #17 (`G:league/notification.graphqls:250`). The two types added after it (`GameResultDisputedNotification`, `GameResultVoidedNotification`, `:260, :272`) carry no number, and this one follows them.
- **Every place a new type must be added** (F13–F17):
  1. `NotificationTemplate` constant.
  2. Storage: nothing. The column is `TEXT`, there is no CHECK, and there are no per-template preferences, email or push templates.
  3. A DTO `LeagueArchivedNotificationGraphQLDto` (`leagueId`, `actorId`, `cancelledGameCount`).
  4. A converter case. The switch is exhaustive, so a missing case is a compile error.
  5. A `GraphQLConfig` type-resolver case. That one fails silently, so `SchemaConventionsTest:876` pins it.
  6. The SDL type.
  7. Three `@BatchMapping`s: `league` (Cerbos-filtered), `leagueName` (unfiltered), `archivedBy`.
  8. A `SchemaConventionsTest.LEAGUE_GROUP_OWNER_FIELDS` entry, `LeagueArchivedNotification.league` → `GATED`.
  9. The listener handler.
  10. `LeagueArchivedEvent` gains the count.
  11. The client: nothing required (W-A2b-2).
- **PD-2 switch point:** the recipient expression in `on(LeagueArchivedEvent)` (DS-M3).
  - **Include the archiver:** pass `null` as the actor to `requests` (one line).
  - **Add organization admins:** a new `NotificationRecipients.organizationAdminsOfLeague(leagueId)` (league → organization lookup + `OrganizationAdminRepository`; `NotificationRecipients` has no org-admin query today, `NotificationRecipients.java:52-104`, and the event carries no `organizationId`), its test, and a union in the handler.
- **People still on a cancelled game's roster who are no longer members** get nothing: leaving clears captaincy, not rosters (`LeagueMembershipServiceImpl.java:169-185`: departure, `clearCaptaincy`, event; no roster write). A hand cancel would tell them; the archive does not (PO-A2b2-11).
- **Cost if wrong:** one handler.

**D6: The pre-archive preview is a read (R5).**
- **Shape:** a nullable field on `League`, resolved by a `@BatchMapping` beside `viewerIsAdmin` (`LeagueController.java:387-407`). It costs one Cerbos batch and one SQL statement per page.
  ```graphql
  """
  What archiveLeague would do if it ran now. Null unless the viewer may archive this League
  (a league admin or an admin of its Organization) and it is not archived. Advisory and read
  without locks: the counts can change before archiveLeague runs, which decides again under
  its own locks.
  """
  archivePreview: LeagueArchivePreview

  """
  What archiving a League would cancel now, and what it would leave unfinished. No game is
  counted twice.
  """
  type LeagueArchivePreview {
    """Upcoming games that archiving cancels (see archiveLeague)."""
    gamesToCancelCount: Int!
    """
    Reported results not yet confirmed, on games archiving does not cancel. They stay
    unconfirmed and do not count in standings.
    """
    unconfirmedResultCount: Int!
    """Games whose start time has passed with no result reported. They stay without a result."""
    unreportedPastGameCount: Int!
    """ACTIVE seasons. Archiving completes them."""
    activeSeasonCount: Int!
  }
  ```
  The `…Count` names (DS-M1) leave the bare nouns free for Later 1's item connections.
- **Why a field and not a query.** The archive screen will already load the `League`. A field needs no new union or error types, and "null unless you may archive" follows `League.members`' "empty for everyone else" convention (`G:league/league.graphqls:101-115`). A `Query.leagueArchivePreview(leagueId)` would need its own union with `LeagueNotFoundError` and `InsufficientLeagueRoleError`, for the same information.
- **Who sees it:** the existing `league` `archive` action (league_admin, which includes org admins), checked with the same `allowedLeagueIds` helper as `administrableLeagueIds` (`LeagueServiceImpl.java:317-346`), and only for ACTIVE leagues. No Cerbos edit. Anonymous viewers get null with no Cerbos call.
- **Counts only, no items.**
  - **No existing query lists these items.** `Season.games(status:)` filters by one status within one season (`SeasonServiceImpl.java:286-302`). It cannot select "future", "unconfirmed" or "no result", and it cannot reach season-less league games. `League` has no games field.
  - **The product wants "links to each item",** which needs a connection per category (`GameConnection`, no `totalCount`, per the repo convention).
  - **Nothing would consume it yet:** the client has no archive UI (F20).
  - **Ruling:** counts now. The three item connections go to Later, with the archive dialog. They are additive fields on the same type, so adding them later breaks nothing.
- **The predicates** (DS-I1, DS-M4), disjoint by construction under either PD-1 answer:
  - `gamesToCancelCount`: `ARCHIVE_CANCELS`, the archive's own constant.
  - `unconfirmedResultCount`: a row with `confirmed_at is null`, on a game that is **not CANCELLED and not in `ARCHIVE_CANCELS`**. It is defined by the row and by what the archive leaves, not by a status list. Checked per status:
    - SCHEDULED in the past, IN_PROGRESS, COMPLETE: counted (an admin can still confirm before archiving).
    - **FINALIZED with an unconfirmed row** (a reported game its scorekeeper then finalized through core `finalizeGameResults`, which runs no league hook, `GameLifecycleServiceImpl.java:117-127`; `GameFinalizationHook` has only `beforeUnfinalize`): counted. It will not count in standings, which is what the admin is warned about; an admin can unfinalize and confirm (DS-M4, Q2).
    - SCHEDULED in the future: in `ARCHIVE_CANCELS` today, so not counted here (it is cancelled and counted once, above). If PD-1 is flipped back it leaves `ARCHIVE_CANCELS` and is counted here, with no edit.
    - CANCELLED: excluded. It can no longer be confirmed (`requireReportable` `:436-437`), so warning about it would mislead.
    - FORFEITED: never unconfirmed (its row is confirmed by construction, `LeagueScheduleServiceImpl.java:296-299`).
    - No status is wrong under this definition.
  - `unreportedPastGameCount`: no row, `start_date <= now`, status SCHEDULED, IN_PROGRESS, COMPLETE **or FINALIZED** (an owner-finalized game with no league result; Q2's default). A game being played at the moment of the preview counts here (PO-A2b2-12).
  - `activeSeasonCount`: the count from `SeasonRepository.findByLeagueIdInAndStatus` (`:30`).
  - **Why disjoint.** `gamesToCancel` needs `start_date > now`, `unreportedPast` needs `start_date <= now`, `unconfirmed` excludes `ARCHIVE_CANCELS`, and `unreportedPast` needs no row while `unconfirmed` needs one. Task 2's `countArchivePreview_bucketsAreDisjoint` pins it.
  - A game can fall in none of the buckets: a FINALIZED or FORFEITED game with a confirmed result, a CANCELLED game, or an IN_PROGRESS game whose start date is still in the future.
- **Cost if wrong:** one field and one type.

**D7: `archiveLeague` reports what it did; idempotency is unchanged (R6).**
- **`ArchiveLeagueResponse` gains `cancelledGameCount: Int!`**, documented "How many upcoming games this call cancelled. 0 when the League was already archived." This is additive.
- **The service returns** `ArchivedLeague(League league, int cancelledGameCount)` (new record in `J:league/competition/service/dto/`) instead of `League` (`LeagueService.java:32`). Its callers are `LeagueController.java:214` and 16 test call sites. Only `LeagueServiceImplTest:447, 473` read the result (F23).
- **Seasons are not counted** in the response. `league.currentSeason` is null afterwards.
- **A second `archiveLeague`, today:** it authorises, returns the league at `:231-233`, and writes, revokes and publishes nothing. **After this change:** the same, and also no sweep, no season change, no notification, and `cancelledGameCount: 0`.
- **Two concurrent archives:** unchanged. The second's flush waits, then fails its version check, and that admin gets `INTERNAL_ERROR` (A1).
- **Cost if wrong:** one field and one record.

**D8: No V1, Cerbos or new lock statement.** The notification column takes any template (F13). The preview reuses `archive`. Locks go through two existing finders. **Cost if wrong:** none found that would need one.

**D9 [T7]: Groups (R9; Task 7, NOT to be implemented without the product owner's explicit yes).** Everything in D1–D8 holds with D9 absent.
- **Today** `archiveGroup` ends its ACTIVE series through an unlocked, unordered `findByGroupIdAndStatus` plus `saveAll`, flushed at commit (`GroupServiceImpl.java:207-213`). It touches no game.
- **What stays open after a group archive today:**
  - Every group game is a series materialisation (`GameFromSeriesServiceImpl.java:152-163` is the only `setGroupId` writer, F11), made by any member up to 7 days ahead (`:48, :133-139`).
  - Those games stay SCHEDULED. They keep their 24 h and 2 h reminders (`OccurrenceNotificationServiceImpl.java:99-124, 217-219`).
  - Members can still `withdrawFromOccurrence` on them, which promotes from the waitlist and notifies (`OccurrenceRsvpServiceImpl.java:204-221, 406-413`).
- **The change.** The series load becomes the existing locked, ordered `findByGroupIdAndStatusOrderByIdAsc` (`GameSeriesRepository.java:24-29`), so series are locked before any game. Then, after the revokes, a scalar id query of the group's SCHEDULED games starting after `now` goes to `cancelForOwnerArchive`.
- **Why the series lock comes first.** A materialiser holds the series row (`SeriesAccess.java:39-45`, `GameFromSeriesServiceImpl.java:107-110`) while it inserts the game. With the series locked before the id query, an in-flight materialisation commits first and is swept, and a later one waits and then sees ENDED. Without it, the series UPDATE at commit waits behind the materialiser, and its game is missed.
- **Withdraw** reads the game unlocked after taking the series lock, and its roster change may lock the game. Because the archive takes series before games, it cannot hold a game that a withdraw needs while waiting for a series.
- **No notification.** Casual-game cancels notify nobody today (`LeagueNotificationFanoutListener.java:177-182`), and no group-archive notification exists. Members would hear nothing, so this is Q1. It is not planned.
- **No preview and no response count for groups.**
- **Without a yes:** Task 7 is not implemented, the PR ships without it, and it moves to Later with the "group archived" notification (Later 12).
- **Cost if wrong:** drop Task 7.

**Everything that changes at the moment of archive** (league; group in the last row):

| Thing | What happens | Method | Locks | Emitted |
|---|---|---|---|---|
| League status | ACTIVE → ARCHIVED | `LeagueServiceImpl.archiveLeague` `saveAndFlush` (today) | league `FOR NO KEY UPDATE` (step 1) | `LeagueArchivedEvent(leagueId, actorId, cancelledGameCount)` (in tx, delivered after commit) |
| Pending invitations, invite links | revoked (today) | `revokePendingForOwner`, `revokeActiveForOwner` | invitation, invite_link rows (step 2) | — |
| Upcoming league games (D1), reported or not (PD-1) | SCHEDULED → CANCELLED | `GameLifecycleService.cancelForOwnerArchive` | game rows in id order (step 4) | `GameCancelledEvent` to `gameEvents` subscribers after commit; **no** application event, **no** `GAME_CANCELLED` |
| The early report on a cancelled game | unchanged: the row stays, unconfirmed; never counted | — | — | — |
| Games started, played, already cancelled, past unstarted | unchanged | — | — | — |
| Unconfirmed results on games not cancelled | unchanged, still excluded from standings | — | — | — (no captain notification, PO) |
| ACTIVE seasons (D4) | → COMPLETED | `LeagueServiceImpl.completeActiveSeasons` (private) | season rows at commit (step 5) | **no** `SeasonStatusChangedEvent` |
| League chat | read-only (today) | `LeagueChatRoomSyncListener.on(LeagueArchivedEvent)` after commit | chat_room row, own tx | — |
| Members | one `LEAGUE_ARCHIVED` each, except the actor | `LeagueNotificationFanoutListener.on(LeagueArchivedEvent)` after commit | own tx | notification rows + `notificationEvents` pushes |
| Reminders, calendar feeds, standings | follow the live rows | jobs and readers, unchanged | — | — |
| **[T7] Group archive** | series ENDED (today, now locked in id order); upcoming group games CANCELLED | `GroupServiceImpl.archiveGroup` → `cancelForOwnerArchive` | group → series (id order) → games (id order) | `GroupArchivedEvent` (unchanged); `gameEvents` pushes |

**Client-visible changes (for the PR):**

| Change | Breaking? |
|---|---|
| `archiveLeague` cancels the league's upcoming games, completes its running seasons and notifies members once | Behaviour; no client calls `archiveLeague` (F20) |
| `ArchiveLeagueResponse.cancelledGameCount: Int!` | No: additive |
| `League.archivePreview: LeagueArchivePreview` and the new type | No: additive |
| `LeagueArchivedNotification` implements `Notification` | No. In today's app it appears as the generic "You have a new notification", with no link, as every league notification does; its wording ships with the league screens (Later 2) (F20) |
| Cancelled games push `GameCancelledEvent` on `gameEvents` | No: an existing event |
| **[T7]** `archiveGroup` cancels the group's upcoming games (only with the product owner's yes) | Behaviour; no client calls it |

## Product-owner decisions

The product owner decided the first six on 2026-11-14. The rest are the controller's defaults, which the PR lists for the product owner to override. Each default has one switch point.

| # | Decision | Default (source) | What each answer costs | Where |
|---|---|---|---|---|
| PO-A2b2-1 | Upcoming games are cancelled when a league is archived | **Cancel** (PO) | — | D1, T3a, T3b |
| PO-A2b2-2 | Results reported but not confirmed stay as they are, shown as unconfirmed, and don't count in standings | **Freeze** (PO) | — | D1, T3a |
| PO-A2b2-3 | Past games that were never reported are left as they are | **Leave** (PO) | — | D1, T3a |
| PO-A2b2-4 | Archiving warns with a summary of what is unfinished but does not block | **Warn** (PO). The backend provides the summary (`League.archivePreview`). The app has no archive screen yet, so the warning itself waits for one (Later 1) | — | D6, T6 |
| PO-A2b2-5 | Every member gets one "this league was archived" notification, saying upcoming games were cancelled, and no per-game "game cancelled" message. **In today's app it appears as the generic "You have a new notification", with no link; its wording ships with the league screens (Later 2)** | **One notification** (PO), carrying the number of cancelled games (controller detail) | **No count:** drop one token and one field | D2, D5, T5 |
| PO-A2b2-6 | Captains whose result is frozen as unconfirmed get nothing extra | **Nothing extra** (PO) | — | D5 |
| PO-A2b2-7 | **PD-1:** an upcoming game is cancelled whether or not a result was reported on it early. The early report never counted; it stays visible on the cancelled game, unconfirmed. (A result on an upcoming game is never a confirmed one: confirming finalizes the game, F26) | **Cancelled too** (controller default, follows the accepted product text; PO may override) | **To keep them instead:** one constant. The kept game would stay "upcoming" in the archived league for ever, keep its "starts in 2 hours" reminder, show as a live event in calendars, and could never be confirmed | **Flip set:** the constant `GameResultRepository.ARCHIVE_CANCELS` (→ `UPCOMING + " and not exists (…)"`); the one SDL sentence in `archiveLeague`'s doc that states PD-1; tests: T2 `findIdsToCancelAtArchive_upcomingGames_reportedOrNot_inIdOrder` and `countArchivePreview_countsEachBucketPerLeague` (fixture C), T3a `archive_cancelsEveryUpcomingGame_reportedOrNot`, `archive_leavesTheEarlyReportOnTheCancelledGame_unconfirmed` and `archive_twice_secondCancelsNothing` (its first archive expects 2) (`books()`'s `upcomingReported`), T3b `reportInFlight_onAnUpcomingGame_archiveWaitsOnTheLeague_thenCancelsIt`, T6 `archivePreview_admin_reportsWhatTheArchiveThenDoes` (counts). `countArchivePreview_bucketsAreDisjoint` needs no change. D1, T2–T3b, T6 |
| PO-A2b2-8 | **PD-2:** who gets the notification: current members only. Not people who left, not placeholder players, not invitees, not organization admins who aren't members. The admin who archived gets none | **Current members, minus the archiver** (controller default, PO may override) | **Include the archiver:** one line (a `null` actor). **Add organization admins:** a new recipients query (league → organization admins), its test, and a union in the handler | D5, T5 |
| PO-A2b2-9 | **PD-3:** a season still running when the league is archived is marked completed, with no separate "season completed" notification. Seasons have no "draft" or "upcoming" state: a season that hasn't started yet is "active" too, and is completed the same way | **Complete quietly, all active seasons** (controller default, PO may override). Otherwise a never-played season stays the league's "current season" forever | **Leave seasons active:** delete one call. **Notify:** publish the season event in that method. Either flip also changes the tests and schema sentences listed in D4's flip set | D4, T4 |
| PO-A2b2-10 | **[T7]** Archiving a group cancels its upcoming group games (at most about a week ahead; group games exist only once a member has opened that week's game). The product write-up leaned no (those games belong to the members who opened them); the product owner leaned yes without signing off; group members would hear nothing (Q1) | **Not implemented without the product owner's explicit yes.** If there is no yes when Tasks 1–6 are done, the PR ships without Task 7 and it moves to Later with the "group archived" notification | **Yes:** Task 7, then schedule the "group archived" notification right after (Later 12) | D9, T7 |
| PO-A2b2-11 | **Accepted residual:** people who left the league but are still on a cancelled game's roster hear nothing (leaving clears captaincies, not rosters). A hand cancel would have told them | **Accept** (design review's recommendation): they chose to leave, and on an invite-only league they could no longer open the game anyway | **Tell them:** add the cancelled games' roster users to the recipients | D5 |
| PO-A2b2-12 | **Accepted residual:** a game being played at the moment of archive stays "in progress". Nobody can report its result afterwards, and the summary counts it among "games played but never reported" | **Accept** (design review's recommendation): the summary is the warning, and the admin can wait for the game to finish before archiving | — | D1, D6 |

**Open questions for the product owner** (found while verifying; each has a default the plan already follows):
- **Q1 [T7]. Telling a group that it was archived.** When a group is archived, its members hear nothing today. Cancelling a casual game also tells nobody, and with Task 7 the group's upcoming games are cancelled silently. *Recommendation:* accept it for now. If group members should be told, a "group archived" notification is a small follow-up of its own (copy and one handler), not part of this PR.
- **Q2. Games finalized without a league result, and results left unconfirmed when a game was finalized.**
  - A game's scorekeeper can mark a played league game as final without anyone reporting a league result. Such a game doesn't count in standings. *Recommendation and default:* count it in the summary's "games played but never reported", since it will stay without a result. The other answer drops one status from one query.
  - The scorekeeper can also finalize a game whose result was reported but not yet confirmed; the result then stays unconfirmed and doesn't count. *Recommendation and default:* count it in "results waiting for confirmation" (an admin can reopen the game and confirm). The other answer adds one status condition to that bucket.

## Verified facts (backend `9a354b5d`, client `6c2f291`)

| # | Claim | Evidence |
|---|---|---|
| F1 | **`archiveLeague` today:** unlocked load, read check, `archive` check (all Cerbos before any lock), already-ARCHIVED → return with no write, `saveAndFlush` (versioned UPDATE locks the row), one `Instant now`, two bulk revokes, `LeagueArchivedEvent`. Nothing touches `game` or `season` | `J:league/competition/service/impl/LeagueServiceImpl.java:223-244` |
| F2 | **Cancel today:** lock → read check → Cerbos `CANCEL` → FSM → `save` → `publishAfterCommit(GameCancelledEvent)` → `log.info`. `CANCEL` is legal only from SCHEDULED. Internal ungated lifecycle methods exist with "no controller exposes this" (`finalizeForConfirmedResult`, `unfinalizeForVoidedResult`) | `J:core/service/impl/GameLifecycleServiceImpl.java:139-159, 171-196`; `J:core/service/GameLifecycleService.java:16-40`; `J:common/shared/GameStatus.java:5-62` |
| F3 | **`publishAfterCommit` = application event now + sink push after commit**; `publish` = sink push now | `J:core/service/impl/GameEventPublisherImpl.java:33-49`; `J:core/service/GameEventPublisher.java:9-16` |
| F4 | **`GameCancelledEvent` consumers:** the league fan-out (league games only → `GAME_CANCELLED` to rosters minus the actor) and the `gameEvents` subscription mapping. No other listener of it or of `GameSubscriptionEvent`; no chat message, hook or reminder registration on cancel | `J:core/service/dto/event/GameCancelledEvent.java:5-11`; `J:league/listener/LeagueNotificationFanoutListener.java:177-190`; `J:core/controller/converter/GameSubscriptionEventToGameSubscriptionEventGraphQLDto.java:39`; `J:configuration/graphql/GraphQLConfig.java:219-220`; `grep -rn "@ApplicationModuleListener\|@EventListener\|ApplicationListener<" J:` |
| F5 | **Reminders poll live status.** League: `findDueGameIds` selects SCHEDULED in `(now, now+2h]`, `remind` re-checks SCHEDULED (unlocked). Series games: materialised SCHEDULED games in the window, re-checked | `J:league/competition/service/impl/LeagueGameReminderServiceImpl.java:45-65`; `J:league/casual/service/impl/OccurrenceNotificationServiceImpl.java:99-124, 217-219` |
| F6 | **Calendar feeds read live rows** (league `:156`, group `:191`); CANCELLED → `Cancelled: ` prefix and `STATUS:CANCELLED` | `J:league/ical/service/impl/IcalFeedServiceImpl.java:156, 191, 300-323`; `J:league/ical/service/IcalSerializer.java:46` |
| F7 | **Standings count only FORFEITED games or confirmed results**, per season. A CANCELLED game without a row and an unconfirmed row never count. No change needed | `J:league/competition/repository/GameResultRepository.java:25-40` |
| F8 | **A future game can carry a result.** Report checks status only (SCHEDULED is reportable); confirm moves SCHEDULED → FINALIZED; forfeit moves SCHEDULED → FORFEITED. So a future SCHEDULED game's row is always unconfirmed (F26) | `J:league/competition/service/GameResultStateRules.java:16-48`; `GameResultServiceImpl.java:136-156, 434-448`; `GameStatus.java:9-13` |
| F26 | **A SCHEDULED game never carries a confirmed result** (verified for the PD-1 ruling). The only writers of a non-null `confirmed_at` are confirm (`GameResultServiceImpl.java:300`, then `finalizeForConfirmedResult` `:302` in the same transaction: `next(CONFIRM_RESULT)`, SCHEDULED → FINALIZED) and forfeit (`LeagueScheduleServiceImpl.java:287` sets FORFEITED, `:299` confirms). If finalizing throws, the whole confirm rolls back. `GameStatus.next` never returns SCHEDULED, so no game returns to it. Every other `setGameStatus` goes through `next` (start, end, finalize, unfinalize → COMPLETE, cancel). No `@Modifying`, native or JDBC write touches `game` or `game_result`. The only other `confirmed_at` writes clear it (re-report `:244`, unfinalize hook `GameResultFinalizationHook.java:57`) | `grep -rn "setGameStatus(\|setConfirmedAt(" J:`; `J:core/service/impl/GameLifecycleServiceImpl.java:78, 98, 122, 145, 164, 190`; `GameStatus.java:5-62`; `grep -rln "update game \|update game_result" J:` → none |
| F9 | **Lock primitives.** `findWithLockById` / `findWithLockByIdInOrderByIdAsc` = `FOR NO KEY UPDATE`, the latter in ascending id order; waits bounded by `lock_timeout` 10 s → `PessimisticLockingFailureException`. Batch score edits use the ordered finder | `J:core/repository/GameRepository.java:24-51`; `src/main/resources/application.yaml:9-12`; `J:core/service/impl/GameParticipantServiceImpl.java:419-426` |
| F10 | **The locked load must be the first load** of a `Game` in the persistence context (an already-managed instance is returned unrefreshed) | `J:league/shared/security/OwnerArchiveGate.java:94-96` (A2b-1's documented reason) |
| F11 | **Who creates league and group games.** League: only `createScheduledGame` (`REQUIRES_NEW` `:142`, share lock `:151`, `setLeagueId` `:184`). Group: only series materialisation (`setGroupId` `:158`, window ±7 days `:48, :133-139`, series lock `:107-110`). `CreateGameRequest` is otherwise built without either | `J:league/competition/service/impl/LeagueScheduleServiceImpl.java:141-198`; `J:league/casual/service/impl/GameFromSeriesServiceImpl.java:98-163`; `J:core/service/impl/GameServiceImpl.java:374, 376`; `grep -rn "setLeagueId(\|setGroupId(" J:` |
| F12 | **Seasons.** `SeasonStatus` = ACTIVE, COMPLETED. `createSeason` creates ACTIVE. `Season` has `@Version`. `setSeasonStatus` and `autoCompleteSeason` publish `SeasonStatusChangedEvent`, and every season writer takes the league share lock first. `League.currentSeason` = newest ACTIVE. Finders `findByLeagueIdAndStatus`, `findByLeagueIdInAndStatus` exist | `J:league/competition/domain/SeasonStatus.java`; `J:league/competition/domain/Season.java:58`; `J:league/competition/service/impl/SeasonServiceImpl.java:106-253`; `J:league/competition/controller/SeasonController.java:189-207`; `J:league/competition/repository/SeasonRepository.java:17, 30` |
| F13 | **Notification storage takes any template:** `@Enumerated(STRING)`, column `TEXT NOT NULL`, no CHECK; preferences hold only a global `notifications_enabled`; `messages.properties` has no league keys; no email or push template per league notification | `J:notification/domain/Notification.java:35-38`; `V1:432-448`; `V1:328-345`; `src/main/resources/messages.properties`; `J:notification/domain/NotificationTemplate.java:3-34` |
| F14 | **Type plumbing.** Converter: exhaustive switch (compile error if a case is missing). Resolver: `case null, default -> null` (silent). Pinned by `everyImplementerOfAnExplicitlyResolvedTypeIsReturnedForSomeDto`. League-typed fields need a `LEAGUE_GROUP_OWNER_FIELDS` entry | `J:notification/controller/converter/NotificationToNotificationGraphQLDto.java:39-240`; `GraphQLConfig.java:279-337`; `T:configuration/graphql/SchemaConventionsTest.java:70-94, 191, 876` |
| F15 | **Fan-out.** After-commit `@ApplicationModuleListener` handlers; `requests` drops the actor; whole-league precedent `SEASON_STATUS_CHANGED`; `leagueMembers` = active memberships; delivery saves and pushes | `LeagueNotificationFanoutListener.java:37-58, 139-151, 303-328`; `J:league/shared/service/NotificationRecipients.java:75-79`; `J:notification/service/impl/NotificationEventListener.java:31-42`; `V1:1009` |
| F16 | **`LeagueArchivedEvent(leagueId, archivedById)`**; one consumer (chat read-only); constructed in tests at two sites | `J:league/competition/event/LeagueArchivedEvent.java:3`; `J:league/listener/LeagueChatRoomSyncListener.java:99-107`; `T:league/listener/LeagueChatRoomSyncListenerTest.java:223, 243` |
| F17 | **Notification link resolvers** for the closest type (`LeagueMemberRemovedNotification`) and the helpers: Cerbos-filtered `leagues`, unfiltered `leagueNames`, `users` | `J:league/shared/controller/LeagueNotificationController.java:230-248, 506-510, 528-536, 562-564`; `G:league/notification.graphqls:1-15, 83-92` |
| F18 | **Who may archive:** `league` `archive` → `league_admin` (league ADMIN or org admin). `viewerIsAdmin` is the batch precedent; `allowedLeagueIds(ids, principal, action)` is the private helper | `P:league.yaml:51-57`; `J:league/competition/controller/LeagueController.java:387-407`; `LeagueServiceImpl.java:317-346` |
| F19 | **`archiveGroup`:** unlocked unordered series load + `saveAll` (flushed at commit), no game touched. A locked ordered series finder exists. Materialise locks the series and checks ACTIVE. Withdraw takes the series lock, reads the game unlocked, requires SCHEDULED and a future start | `J:league/casual/service/impl/GroupServiceImpl.java:192-223`; `J:league/casual/repository/GameSeriesRepository.java:19, 24-29`; `J:league/casual/service/impl/SeriesAccess.java:39-60`; `J:league/casual/service/impl/OccurrenceRsvpServiceImpl.java:204-221, 406-413` |
| F20 | **Client.** No call to `archiveLeague`, `archiveGroup` or `archiveOrganization` anywhere (no archive UI). Notifications: five core types rendered; every other `__typename` (all league types) shows `"You have a new notification"`. The client schema was last synced after A2a (#115): W-A2b-1 has not run yet | `grep -rln "archiveLeague\|archiveGroup\|archiveOrganization" W:src W:__tests__ W:tests` → none; `W:src/components/notification/notification-item.tsx:32-93`; `W:src/lib/types/notification.ts:61-80`; `W:messages/en.json:878-880`; `git -C W: log -- schema.graphqls` → `96b3870` |
| F21 | **Existing tests this changes.** (a) `LeagueScheduledJobsIntegrationTest.pastEndDate_archivedLeague_staysActive_andNobodyIsNotified` asserts ACTIVE after archive (breaks under D4). (b) `ArchivedCompetitionFreezeIntegrationTest.setSeasonStatus_archived_admin_returnsLeagueArchivedError_statusUnchanged` sets COMPLETED and asserts ACTIVE (breaks). (c) `LeagueGameViewerCanIntegrationTest`'s archived tests use a game three days ahead, which the sweep cancels, so they would pass for the wrong reason (all flags false because CANCELLED). (d) `LeagueServiceImplTest` reads the archive's return value | `T:integration/LeagueScheduledJobsIntegrationTest.java:170-195`; `T:integration/ArchivedCompetitionFreezeIntegrationTest.java:370-384`; `T:integration/LeagueGameViewerCanIntegrationTest.java:228-251, 384-…, 483-500` + `T:integration/LeagueTestFixtures.java:78-87`; `T:league/competition/service/impl/LeagueServiceImplTest.java:443-478` |
| F22 | **Race harness.** `waiterBehind` / `waiterBehindThenProbe` / `assertGameRowFree` / `typename` / `principal`; `GameRowLockGate.holding(...)` runs any step in a held transaction (precedent: a raw `select … for update` gate, `forResourceMetadata`); `awaitWaiterOn` follows the transitive blocking chain. A2b-1's race and freeze fixtures start their games a day in the past | `T:integration/ArchiveRaceSupport.java:28-147`; `T:integration/GameRowLockGate.java:41-56, 91-100, 117-125, 169-180`; `T:integration/ArchiveCompetitionRaceIntegrationTest.java:389-410`; `T:integration/ArchivedCompetitionFreezeIntegrationTest.java:720-744` |
| F23 | **`archiveLeague` wiring.** Controller maps `League` → `ArchiveLeagueResponseGraphQLDto(league)`; SDL response, union and doc. Service callers: the controller and 16 test sites, of which only `LeagueServiceImplTest:447, 473` read the result | `LeagueController.java:210-221`; `J:league/competition/controller/dto/ArchiveLeagueResponseGraphQLDto.java`; `G:league/league.graphqls:245-247, 327-330, 417-434`; `J:league/competition/service/LeagueService.java:32`; `grep -rn "Service.archiveLeague(\|service.archiveLeague(" src` |
| F24 | **Cancel-path tests to keep green:** `CoreCancelGameIntegrationTest` (notification `:119`, subscription `:218`, casual `:248`), `GameLockConcurrencyIntegrationTest` (cancel races), `GameLifecycleServiceImplTest` | `T:integration/CoreCancelGameIntegrationTest.java:119-247`; `T:core/service/impl/GameLifecycleServiceImplTest.java` |
| F25 | **Not re-verified:** the inventory's claim that `LeaguePersonaJourneyIntegrationTest`'s confirmed game starts in the future. Its post-archive assertions (`:208-210`: the confirmed game stays `CONFIRMED`, the hand-cancelled one `CANCELLED`) hold under this plan either way, because neither is SCHEDULED | `T:integration/LeaguePersonaJourneyIntegrationTest.java:188-210` |

## Review Focus

For the **database reviewer**:
1. **The sweep's lock sequence (D3).** Reviewed: no opposite-order pair found. Pins (Task 3b): `batchScoreEditInFlight_acrossTwoUpcomingGames_archiveWaitsHoldingNoGame` (the one that depends on id order, DB-I2), `startGameInFlight_onAnUpcomingGame_archiveWaitsOnTheGame_thenLeavesItInProgress`, `scheduleInFlight_archiveWaitsBehindItsShareLock_thenCancelsTheNewGame`, `archiveInFlight_rescheduleOfAGameItCancels_waitsOnTheLeague_thenGetsLeagueArchived`, `archive_upcomingGameLockedPastLockTimeout_failsWholly_nothingChanged`. Task 4: `seasonAutoCompleteInFlight_archiveWaits_thenSucceeds`, `archiveInFlight_seasonAutoComplete_waitsOnTheLeague_thenSkips`. **[T7]** `materializeInFlight_archiveGroupWaitsOnTheSeries_thenCancelsTheNewGame`.
2. **The result term** (D1). Under the PD-1 ruling the sweep has no result term. Should it ever be flipped back, the review confirmed every `game_result` insert or delete takes the league share lock first.
3. **Sweep size, one transaction (D3).** Estimates, not measurements, with the two real bounds now stated (N round trips, 65,535 parameters). No chunking; the bound's shape, if ever needed, is in Later 13.
4. **The persistence context (F10; O-A2b2-4).** An accepted residual; the review's reasoning is recorded there. No check in this PR.
5. **The preview's SQL (Task 2).** One grouped native `count(*) filter (…)`. The correlated `not exists`, if PD-1 is flipped back, runs as a per-row SubPlan. `GameResultRepositoryTest` is its first execution; no `EXPLAIN` was run.
6. **[T7] Group series locked in id order at archive.** Reviewed: departure cleanup, RSVPs and series writers all take series first, in the same order.

For the **design (GraphQL shape) reviewer**:
7. **`League.archivePreview` as a nullable field**, counts only (D6). Reviewed: a field, with `…Count` names (DS-M1).
8. **`ArchiveLeagueResponse.cancelledGameCount`** (D7). Reviewed: no season count.
9. **`LeagueArchivedNotification`** (D5). Reviewed: `archivedBy` stays; the league-wide count needs league-wide copy (Later 2).
10. **The internal core method** `cancelForOwnerArchive` (D2). Reviewed: name, `MANDATORY` and no authorization stand; `pushAfterCommit` kept with a clarified Javadoc.

## Rulings on review findings

The controller's rulings (`.superpowers/sdd/plan-A2b2/review-rulings.md`, binding) on `a2b2-plan-design-review.md` (DS-*) and `a2b2-plan-db-review.md` (DB-*):
- **PD-1 flip: changed.** An upcoming game is cancelled whether or not a result was reported on it. Verified first (F26): a SCHEDULED game never carries a confirmed result, so the ruling applies with no exception. The early report stays on the cancelled game, unconfirmed (D1, pinned in T3a). PO-A2b2-7 reworded, with the flip set.
- **DS-I1: accepted.** `UPCOMING` and `ARCHIVE_CANCELS` (`= UPCOMING`) in T2; the unconfirmed bucket excludes `ARCHIVE_CANCELS` (D6); the flip set in PO-A2b2-7; PD-1 stated once in SDL, in `archiveLeague`'s doc (T3a); `countArchivePreview_bucketsAreDisjoint` in T2.
- **DS-M1: accepted.** `gamesToCancelCount`, `unconfirmedResultCount`, `unreportedPastGameCount`, `activeSeasonCount` (D6, T6).
- **DS-M2: accepted.** Goal, PO-A2b2-5 and the client-visible table.
- **DS-M3: accepted.** D5's PD-2 switch point and PO-A2b2-8.
- **DS-M4: accepted.** The unconfirmed bucket is defined by the row and by what the archive leaves, checked per status (D6; no status found where it is wrong). A FINALIZED-with-unconfirmed-row fixture row in T2; Q2 extended.
- **DS-M5: accepted, all five.** `GameCancelledEvent` and `publishAfterCommit` Javadocs (D2, T1); the `COMPLETED` doc's "(not once the League is archived)" (T4); `archivedBy`'s doc (D5); numbering, with the reason for none (D5).
- **DS-M6: kept `pushAfterCommit`**, with the reviewer's Javadoc (D2, T1).
- **DS-M7: accepted.** The Javadoc precondition (D2, T1); the ready-gate grep stays (T8).
- **DS-M8: accepted.** Later 2.
- **DS-M9: accepted.** Task 3 split into 3a (the sweep) and 3b (the races, run on 3a's code). Nothing else renumbered.
- **Reviewer's product questions 1 and 3: accepted** as residuals PO-A2b2-11 and PO-A2b2-12. **Question 2:** the PD-1 flip. **Question 4:** Task 7 marked "NOT to be implemented without the product owner's explicit yes"; every Task-7-only line is marked **[T7]**, and Tasks 1–6, the ready gate, the PR text and the client section are correct without it.
- **DB-I1: accepted, steps 1–5.** T3b's lock-timeout row uses a 20 s tester, holds the gate until the call returns, asserts the top-level error and the absence of every outcome including the `event_publication` row; the service-level twin is a few lines and is included; the harness Javadoc gains the `responseTimeout` sentence.
- **DB-I2: accepted.** `batchScoreEditInFlight_acrossTwoUpcomingGames_archiveWaitsHoldingNoGame` in T3b, with mutation check (f); "and nothing can deadlock" dropped from `startGameInFlight_…`.
- **DB-M1: accepted, the wording option.** One log statement, count only, worded to stay true on rollback (Global Constraints, T1).
- **DB-M2: accepted.** O-A2b2-1 and D3 reworded.
- **DB-M3: accepted, text only.** D3's two bounds; Later 13's slice shape; `hibernate.jdbc.batch_size` to Later 15.
- **DB-M4: accepted.** `archiveInFlight_seasonAutoComplete_waitsOnTheLeague_thenSkips` in T4; the D3 sentence; the `GameRepository` Javadoc line in T1.
- **DB-M5: accepted.** `GAMES_IN_ID_ORDER_LOCK = "id for no key update"`; **[T7]** one `SERIES_LOCK = "from game_series"` fragment, with only one waiter per row.
- **DB-M6: accepted.** The empty-set guard (T6); the SubPlan note (T2).
- **DB unsettled question 1:** stays an accepted residual, with the reviewer's reasoning in O-A2b2-4.
- **Declined:** none.

## Open issues (plan defaults; the owning task's reviewer confirms or overrides)

- **None found that makes the plan unsound as scoped.** Cancel can be made silent without a redesign (D2), and the sweep can be ordered safely (D3).
- **O-A2b2-0: nothing needs a V1 or Cerbos change** (D8). If a task finds otherwise, it stops and reports BLOCKED.
- **The PD-1 ruling applies without exception** (F26): no SCHEDULED game can carry a confirmed result, so the sweep never cancels a game whose result counts.
- **O-A2b2-1: a reminder may still go out for a game being cancelled.** `LeagueGameReminderServiceImpl.remind` reads the game unlocked (F5), and its claim insert takes only `FOR KEY SHARE` on the game, so a reminder never waits on the sweep (DB-M2). A reminder run that reads SCHEDULED during the archive sends one "starts in 2 hours" for a game cancelled at the archive's commit. The window is the archive's hold: typically well under a second, up to about 10 s when a swept game is busy. It needs a game starting within 2 h. Accept.
- **O-A2b2-2: ungated core writes can still change an archived league's games** until A2b-3. For example, `updateGame` can move a past game into the future after the sweep, which leaves an upcoming SCHEDULED game in an archived league. The sweep's re-check makes it skip, never fail, on games changed during it (D1). Accept; A2b-3 closes it.
- **O-A2b2-3: "scheduled" then "league archived".** A game scheduled just before the archive (the owed race, Task 3b) sends its rosters `GAME_SCHEDULED`, and is then cancelled silently. Those players get "game scheduled", then "league archived, N upcoming games cancelled". Accept.
- **O-A2b2-4: persistence-context residual**, shared with A2b-1, accepted; no check in this PR. The risk is a request whose earlier mutation field loaded the same game into a persistence context that the archive's transaction then reuses: core's locked load would return that instance unrefreshed (F10). The database review's reasoning that it likely cannot arise: with `spring.threads.virtual.enabled: true` (`application.yaml:22-24`), Spring Boot hands the GraphQL controller configurer the application task executor (`spring-boot-graphql-4.1.1` `GraphQlAutoConfiguration.java:156-161`), and Spring for GraphQL runs blocking controller methods on it (`AnnotatedControllerDetectionSupport.java:98-99, 344-347`). Each mutation field would then run off the servlet thread, so open-in-view's thread-bound EntityManager is not shared. Not verified at runtime; a one-off log of `TransactionSynchronizationManager.hasResource(emf)` in a mutation would settle it.
- **O-A2b2-5: a lock timeout or a concurrent second archive still gives a top-level `INTERNAL_ERROR`** (A2b-1 O-A2b1-6; Later 6). Nothing is changed, and a retry works. A gated write queued behind a slow archive past its own `lock_timeout` gets the same class of error (D3, DB-M2).
- **O-A2b2-6: the preview and the archive can disagree.** The preview is read unlocked at one instant, the archive at another. It is documented as advisory (D6). The parity test compares them with nothing in between.
- **O-A2b2-7: brief vs code.**
  - **PD-3's "upcoming/draft" season does not exist** (F12); D4 covers future-start ACTIVE seasons instead.
  - **R7's "callout style plan-A2a used"** has no source: plan-A2a has no V1 callout, and none is needed here.
  - **R5's "existing list queries may already serve [links]"**: they do not (D6).
  - **R2's chat/system messages, reminder scheduling and module hooks on cancel**: there are none (F4).
- **O-A2b2-8: the client schema is behind** (F20). W-A2b-1 has not run yet, so W-A2b-2's sync may carry A2b-1's changes too. Its verification covers both.
- **O-A2b2-9 [T7]: Task 7 waits for the product owner's explicit yes** (PO-A2b2-10). Without one, the PR ships Tasks 1–6 and the ready gate, and Task 7 moves to Later 12.

## File map

Counts are given without Task 7; **[T7]** marks what Task 7 alone adds.

- **Create (main, 5):** `J:league/competition/repository/ArchivePreviewCountsRow.java` (T2), `J:league/competition/service/dto/ArchivedLeague.java` (T3a), `J:notification/controller/dto/LeagueArchivedNotificationGraphQLDto.java` (T5), `J:league/competition/service/dto/LeagueArchivePreview.java` and `J:league/competition/controller/dto/LeagueArchivePreviewGraphQLDto.java` (T6).
- **Modify (main Java, 17; [T7] 18):**
  - core: `J:core/service/{GameEventPublisher,GameLifecycleService}.java`, `J:core/service/impl/{GameEventPublisherImpl,GameLifecycleServiceImpl}.java`, `J:core/service/dto/event/GameCancelledEvent.java` (Javadoc) and `J:core/repository/GameRepository.java` (Javadoc, DB-M4) (T1). **[T7]** `GameRepository` also gains the group id query (no new file).
  - league: `J:league/competition/repository/GameResultRepository.java` (T2), `J:league/competition/service/LeagueService.java` and `J:league/competition/service/impl/LeagueServiceImpl.java` (T3a–T6), `J:league/competition/controller/LeagueController.java` (T3a, T6), `J:league/competition/controller/dto/ArchiveLeagueResponseGraphQLDto.java` (T3a), `J:league/competition/event/LeagueArchivedEvent.java`, `J:league/listener/LeagueNotificationFanoutListener.java` and `J:league/shared/controller/LeagueNotificationController.java` (T5). **[T7]** `J:league/casual/service/impl/GroupServiceImpl.java`.
  - notification: `J:notification/domain/NotificationTemplate.java`, `J:notification/controller/converter/NotificationToNotificationGraphQLDto.java` (T5).
  - configuration: `J:configuration/graphql/GraphQLConfig.java` (T5).
- **Modify (SDL, 3; [T7] 4):** `G:league/league.graphqls` (T3a–T6), `G:league/season.graphqls` (T4, the `COMPLETED` doc), `G:league/notification.graphqls` (T5). **[T7]** `G:group/group.graphqls` (the `archiveGroup` doc).
- **Create (test, 1):** `T:integration/ArchiveClosesTheBooksIntegrationTest.java` (T3a; later tasks add to it).
- **Modify (test):**
  - `T:core/service/impl/{GameLifecycleServiceImplTest,GameEventPublisherImplTest}` (T1)
  - `T:league/competition/repository/GameResultRepositoryTest` (T2)
  - `T:league/competition/service/impl/LeagueServiceImplTest` (T3a–T6)
  - `T:league/competition/controller/LeagueControllerGraphQlTest` (T3a, T6)
  - `T:integration/LeagueGameViewerCanIntegrationTest` (T3a, F21c)
  - `T:integration/{ArchiveCompetitionRaceIntegrationTest,ArchiveRaceSupport}` (T3b, T4, T5; **[T7]**)
  - `T:integration/{LeagueScheduledJobsIntegrationTest,ArchivedCompetitionFreezeIntegrationTest}` (T4, F21a–b)
  - `T:league/listener/{LeagueNotificationFanoutListenerTest,LeagueChatRoomSyncListenerTest}`, `T:notification/controller/converter/NotificationToNotificationGraphQLDtoTest`, `T:league/shared/controller/LeagueNotificationControllerGraphQlTest`, `T:configuration/graphql/SchemaConventionsTest`, `T:integration/LeagueNotificationIntegrationTest` (T5)
  - **[T7]** `T:league/casual/service/impl/GroupServiceImplTest`

**Shared test fixtures (Tasks 3a and 3b create them; later tasks reuse them):**
- **`ArchiveClosesTheBooksIntegrationTest`** (T3a) provisions `admin` (league creator), `homeCaptain`, `awayCaptain`, `member` and `stranger`. Its helper `Books books()` uses `LeagueTestFixtures` to build an UNLISTED league with one season and teams Home and Away. The captains are rostered and set as captains, and `member` is added with no role. It schedules six PUBLIC games (the `scheduleGame(…, Instant)` overload):
  - `upcoming`: +3 days.
  - `upcomingReported`: +3 days, reported by `homeCaptain`, unconfirmed (the archive cancels it too: PD-1).
  - `upcomingConfirmed`: +3 days, reported and confirmed by `awayCaptain`, so FINALIZED.
  - `pastUnreported`: −1 day.
  - `pastReported`: −1 day, reported, unconfirmed.
  - `cancelledBefore`: +3 days, cancelled through `cancelGame` before the archive.

  So the archive of `books()` cancels two games (`upcoming`, `upcomingReported`). It returns a record of the ids. `archive(leagueId)` runs `archiveLeague { __typename ... on ArchiveLeagueResponse { cancelledGameCount } }` as `admin` and returns the count. SQL checks use `JdbcTemplate`, and notification checks use the `notifications(first: 50)` query and `awaitNoIncompletePublications()` (the `LeagueScheduledJobsIntegrationTest` helpers' pattern).
- **`ArchiveRaceSupport`** (T3b) gains:
  - `GAMES_IN_ID_ORDER_LOCK = "id for no key update"` (DB-M5). Only the ordered finder renders `… order by <alias>.id for no key update`; the single-row finder renders `… id=$1 for no key update`, which this never matches, and no Hibernate alias appears in the fragment (`GameRepositoryLockSqlTest.java:56, 69`). That test's pattern allows an optional ` asc` before `for`: if the rendered SQL carries it, the constant becomes `"id asc for no key update"`. Read the SQL that test logs to decide.
  - `GAME_INSERT = "insert into game ("`.
  - **[T7]** `SERIES_LOCK = "from game_series"`, used where only one waiter exists.
  - A class-Javadoc sentence (DB-I1): `A call expected to wait for lock_timeout needs a tester with responseTimeout above 10 s: GraphQlTester's default is 5 s.`
  - The implementer confirms each fragment against the statement text `awaitWaiterOn` prints on failure.
- **`ArchiveCompetitionRaceIntegrationTest`** (T3b) gains `upcomingGame(Competition)`: another game between the same teams, three days ahead.

---

### Task 1: Core's silent cancel for an owner archive (D2)

**Seat:** `database-reviewer`. **Tier:** standard. **Skills:** `jpa-patterns`, `springboot-test-driven-development`.

**Files:**
- `J:core/service/GameEventPublisher.java`: add `void pushAfterCommit(GameSubscriptionEvent event);` with Javadoc `The after-commit half of publishAfterCommit: pushes to the same sink as publish once the current transaction commits, and publishes no application event, so no listener runs. For a change that is shown live but announced elsewhere (an owner archive's cancels).` `publishAfterCommit`'s Javadoc `:11-16` gains `It is publishEvent plus pushAfterCommit.` (DS-M5, DS-M6).
- `J:core/service/impl/GameEventPublisherImpl.java`: implement it by moving the `registerSynchronization` block (`:43-48`) into it. `publishAfterCommit` becomes `applicationEventPublisher.publishEvent(event); pushAfterCommit(event);`.
- `J:core/service/GameLifecycleService.java`: declare `List<Long> cancelForOwnerArchive(Collection<Long> gameIds, Instant archivedAt, Long actorId);` with D2's Javadoc. The Javadoc says: SCHEDULED and starting after `archivedAt`, decided from the locked rows; locks in id order; no authorization, for the owner's archive only, inside its transaction (`MANDATORY`); "no controller exposes this"; **precondition: the caller holds the owner row lock and has authorised `archive` on the owner** (DS-M7); pass ids from a scalar query; notifies nobody; returns the cancelled ids in ascending order.
- `J:core/service/impl/GameLifecycleServiceImpl.java`: implement it with `@Transactional(propagation = Propagation.MANDATORY)`, D2's shape and the one `log.info("Cancelling {} game(s) for an owner archive; this commits or rolls back with it", ids.size())` (count only; DB-M1). Extract `private Game applyCancel(Game game)` from `cancelGame` `:190-191` and call it from both.
- `J:core/service/dto/event/GameCancelledEvent.java`: D2's Javadoc sentence (DS-M5).
- `J:core/repository/GameRepository.java`: the exception list in `findWithLockById`'s Javadoc (`:29-36`) gains `An owner archive locks league → games (id order) → seasons, the inverse of deleteSeason's season → games; that is safe because deleteSeason takes the league share lock first.` (DB-M4). Javadoc only.
- Tests: `GameLifecycleServiceImplTest`, `GameEventPublisherImplTest`.

**Interfaces:** produces `GameLifecycleService.cancelForOwnerArchive(Collection<Long>, Instant, Long): List<Long>` and `GameEventPublisher.pushAfterCommit(GameSubscriptionEvent)`.

- [ ] **Step 1: Failing tests**
```java
// GameLifecycleServiceImplTest — new @Nested CancelForOwnerArchive (ARCHIVED_AT = a fixed Instant; ACTOR_ID)
@Test void upcomingScheduledGames_cancelledInIdOrder_returnsTheirIds() {
  /* findWithLockByIdInOrderByIdAsc(List.of(1L, 2L)) → [g1 SCHEDULED +1d, g2 SCHEDULED +2d];
     result [1, 2]; both CANCELLED; save(g1), save(g2) in order */ }
@Test void decidesFromTheLockedRows_skipsStartedPastCancelledAndStartingAtTheArchive() {
  /* locked rows: IN_PROGRESS +1d, SCHEDULED −1h, CANCELLED +1d, SCHEDULED at exactly ARCHIVED_AT
     → result empty; save never; pushAfterCommit never; no InvalidGameStatusTransitionException */ }
@Test void pushesGameCancelledToSubscribers_publishesNoApplicationEvent() {
  /* ArgumentCaptor<GameSubscriptionEvent> on pushAfterCommit: GameCancelledEvent(1L, leagueId, null, ACTOR_ID, null, ARCHIVED_AT);
     verify(gameEventPublisher, never()).publishAfterCommit(any()) */ }
@Test void noAuthorization_noReadCheck() { /* verifyNoInteractions(permissionService, gameService, gameOwnershipResolver) */ }
@Test void emptyIds_locksNothing() { /* result empty; verify(gameRepository, never()).findWithLockByIdInOrderByIdAsc(any()) */ }
@Test void neverLoadsAGameBeforeTheLock() { /* verify(gameRepository, never()).findById(any()); never findAllById; never findWithLockById */ }
@Test void joinsTheCallersTransactionOnly() {
  /* reflection: GameLifecycleServiceImpl.class.getMethod("cancelForOwnerArchive", Collection.class, Instant.class, Long.class)
     .getAnnotation(Transactional.class).propagation() == Propagation.MANDATORY */ }
// Existing cancelGame tests are guards for the applyCancel extraction.
// GameEventPublisherImplTest
@Test void pushAfterCommit_pushesOnlyAfterCommit_publishesNoApplicationEvent() {
  /* TransactionSynchronizationManager.initSynchronization(); subscribe(gameId) with StepVerifier;
     pushAfterCommit(event) → nothing emitted yet; run the registered synchronizations' afterCommit() → emitted;
     verify(applicationEventPublisher, never()).publishEvent(any()); clearSynchronization() in finally */ }
@Test void publishAfterCommit_stillPublishesTheApplicationEvent_andPushesAfterCommit() { /* guard for the refactor */ }
```
- [ ] **Step 2: RED.** Declare both methods. `cancelForOwnerArchive` returns `List.of()`, and `pushAfterCommit` does nothing. Then run `./gradlew test --tests "*.GameLifecycleServiceImplTest" --tests "*.GameEventPublisherImplTest" 2>&1 | tee .superpowers/sdd/plan-A2b2/t1-red.log`. Expected:
  - `upcomingScheduledGames_…` and `pushesGameCancelled_…` fail: nothing is cancelled or pushed.
  - `pushAfterCommit_…` fails: nothing is emitted.
  - `joinsTheCallersTransactionOnly` fails: the annotation is missing.
  - `decidesFromTheLockedRows_…`, `noAuthorization_…`, `emptyIds_…` and `neverLoadsAGame…` pass vacuously; they must still pass at GREEN.
  - Every existing test passes.
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 command plus `--tests "*.CoreCancelGameIntegrationTest" --tests "*.GameLockConcurrencyIntegrationTest" --tests "*.GameResultEventsSubscriptionIntegrationTest"`, then the full suite.
- [ ] **Step 5: Mutation checks** (revert each after it fails; record the failing test in the report):
  - (a) `pushAfterCommit` → `publishAfterCommit` in `cancelForOwnerArchive`: `pushesGameCancelled_…` fails.
  - (b) Drop the SCHEDULED/start re-check: `decidesFromTheLockedRows_…` fails (the FSM throws on IN_PROGRESS, or the past game is cancelled).
  - (c) `findWithLockByIdInOrderByIdAsc` → `findAllById`: `neverLoadsAGame…` fails.
  - (d) `pushAfterCommit` emitting at once instead of after commit: `pushAfterCommit_pushesOnlyAfterCommit_…` fails.
- [ ] **Step 6: Commit** `feat(games): a silent cancel for an owner's archive, locking games in id order`.

### Task 2: What an archive would cancel and leave unfinished: the shared queries (D1, D6)

**Seat:** `database-reviewer`. **Tier:** cheap. **Skills:** `postgres-patterns`, `jpa-patterns`.

**Files:**
- `J:league/competition/repository/GameResultRepository.java`:
  - **The constants** (DS-I1), named for what they select:
    - `String UPCOMING = "g.game_status = 'SCHEDULED' and g.start_date > :now";` Javadoc: `A league game not started by the clock.`
    - `String ARCHIVE_CANCELS = UPCOMING;` Javadoc: `The games an archive cancels: every upcoming game, reported or not (PD-1). The one PD-1 switch point: to keep upcoming games with a reported result, append " and not exists (select 1 from game_result pending where pending.id = g.id)". The archive's id query and every preview bucket are written against it, so they cannot drift and stay disjoint.`
  - `@Query(value = "select g.id from game g where g.league_id = :leagueId and " + ARCHIVE_CANCELS + " order by g.id", nativeQuery = true) List<Long> findIdsToCancelAtArchive(@Param("leagueId") Long leagueId, @Param("now") Instant now);` Javadoc: `Unlocked, scalar: the caller locks the games afterwards, by id.`
  - `@Query(nativeQuery = true)` `List<ArchivePreviewCountsRow> countArchivePreview(@Param("leagueIds") Collection<Long> leagueIds, @Param("now") Instant now)`:
    ```sql
    select g.league_id as leagueId,
      count(*) filter (where <ARCHIVE_CANCELS>) as gamesToCancel,
      count(*) filter (where r.id is not null and r.confirmed_at is null
                         and g.game_status <> 'CANCELLED'
                         and not (<ARCHIVE_CANCELS>)) as unconfirmedResults,
      count(*) filter (where r.id is null and g.start_date <= :now
                         and g.game_status in ('SCHEDULED', 'IN_PROGRESS', 'COMPLETE', 'FINALIZED')) as unreportedPastGames
    from game g left join game_result r on r.id = g.id
    where g.league_id in (:leagueIds)
    group by g.league_id
    ```
    - A league with no games has no row. Callers never pass an empty collection (T6's guard, DB-M6).
    - If PD-1 is flipped back, the correlated `not exists` inside `FILTER` cannot become an anti-join, so it runs as a SubPlan: one `game_result_pkey` probe per league game. That is cheap. `GameResultRepositoryTest` is the first execution of this SQL; no `EXPLAIN` was run (DB-M6).
- Create `J:league/competition/repository/ArchivePreviewCountsRow.java`: an interface projection (like `StandingsRawRow`) with `Long getLeagueId(); long getGamesToCancel(); long getUnconfirmedResults(); long getUnreportedPastGames();`.
- Tests: `GameResultRepositoryTest` (SQL inserts, like its existing `insertGame` helpers).

**Interfaces:** produces `GameResultRepository.UPCOMING` and `ARCHIVE_CANCELS` (the PD-1 switch point), `findIdsToCancelAtArchive(Long, Instant): List<Long>`, `countArchivePreview(Collection<Long>, Instant): List<ArchivePreviewCountsRow>`.

- [ ] **Step 1: Tests** (guards once the methods are declared, as A2b-1's finder was)
```java
// GameResultRepositoryTest @Nested ArchiveBooks — one fixture: league L with (inserted in this order, so ids ascend)
//   B, A: SCHEDULED +1d, no row                                           → cancel
//   C: SCHEDULED +1d, unconfirmed row (an early report; PD-1)             → cancel (not unconfirmed)
//   D: FINALIZED +1d, confirmed row                                       → none
//   E: SCHEDULED −1d, no row                                              → unreported past
//   F: COMPLETE −1d, unconfirmed row                                      → unconfirmed
//   G: FINALIZED −1d, no row (owner-finalized)                            → unreported past (Q2)
//   K: FINALIZED −1d, unconfirmed row (reported, then finalized by core)  → unconfirmed (DS-M4, Q2)
//   H: CANCELLED +1d, no row; H2: CANCELLED +1d, unconfirmed row          → none; none
//   H3: CANCELLED −1d, no row (cancelled earlier, start now passed; T2-I1) → none
//   I: IN_PROGRESS −1h, no row                                            → unreported past
//   J: FORFEITED −1d, confirmed forfeit row                               → none
//   plus league M's SCHEDULED +1d game, a group game SCHEDULED +1d, league N with no games,
//   and league P whose only game is SCHEDULED +1d with an unconfirmed row
@Test void findIdsToCancelAtArchive_upcomingGames_reportedOrNot_inIdOrder() { /* [B, A, C]; not M's, not the group game */ }
@Test void findIdsToCancelAtArchive_startingExactlyNow_isNotUpcoming() { /* start_date = now → excluded */ }
@Test void countArchivePreview_countsEachBucketPerLeague() { /* L: gamesToCancel 3, unconfirmed 2 (F, K), unreportedPast 3 (E, G, I); M: 1, 0, 0; N absent */ }
@Test void countArchivePreview_bucketsAreDisjoint() {
  /* P (one game, upcoming with an unconfirmed report): gamesToCancel + unconfirmed + unreportedPast == 1;
     and for L the three counts sum to 8, the number of distinct games the fixture puts in some bucket
     (A, B, C, E, F, G, I, K; D, H, H2, J are in none). Holds under either PD-1 answer. */ }
@Test void countArchivePreview_gamesToCancelEqualsTheIdsTheArchiveWouldCancel() { /* parity: L's gamesToCancel == findIdsToCancelAtArchive(L, now).size() */ }
```
- [ ] **Step 2: Run** `./gradlew test --tests "*.GameResultRepositoryTest" --tests "*.LeagueGameIndexCoverageTest" 2>&1 | tee .superpowers/sdd/plan-A2b2/t2.log` → pass. Then the full suite.
- [ ] **Step 3: Mutation checks:**
  - (a) **The PD-1 flip:** set `ARCHIVE_CANCELS` to `UPCOMING + " and not exists (…)"`. Exactly the flip-set tests fail here (`findIdsToCancelAtArchive_upcomingGames_…` loses C; `countArchivePreview_countsEachBucketPerLeague` becomes 2, 3, 3); `countArchivePreview_bucketsAreDisjoint` still passes (P: 0 + 1 + 0). Record it, then revert.
  - (b) Drop `and not (<ARCHIVE_CANCELS>)` from the unconfirmed bucket: `bucketsAreDisjoint` fails on P (2).
  - (c) `>` → `>=`: `…startingExactlyNow…` fails.
  - (d) Drop `'FINALIZED'` from the past bucket: `countArchivePreview_countsEachBucketPerLeague` fails on 3.
  - (e) Replace the unconfirmed bucket's `<> 'CANCELLED'` with the old status list (`in ('SCHEDULED','IN_PROGRESS','COMPLETE')`): it fails on K.
  - (f) Drop `order by g.id`: the order assertion fails. If Postgres happens to return the rows in id order anyway, record that and keep (a)–(e).
- [ ] **Step 4: Commit** `feat(leagues): the queries for what archiving a league would cancel and leave unfinished`.

### Task 3a: Archiving a league cancels its upcoming games, with no message per game (D1–D3, D7)

**Seat:** `database-reviewer`. **Tier:** most capable. **Skills:** `jpa-patterns`, `postgres-patterns`, `springboot-test-driven-development`, `graphql-best-practice`. The lock races are Task 3b (DS-M9).

**Files:**
- `J:league/competition/service/dto/ArchivedLeague.java` (create): `public record ArchivedLeague(League league, int cancelledGameCount) {}`.
- `J:league/competition/service/LeagueService.java:32`: `ArchivedLeague archiveLeague(Long leagueId, PlaygroundPrincipal principal);`. Its Javadoc states the sweep, its predicate, and idempotency (D7).
- `J:league/competition/service/impl/LeagueServiceImpl.java`:
  - The constructor gains `GameResultRepository gameResultRepository, GameLifecycleService gameLifecycleService` (last).
  - `archiveLeague`: already ARCHIVED → `new ArchivedLeague(league, 0)`. After the two revokes, `List<Long> cancelled = gameLifecycleService.cancelForOwnerArchive(gameResultRepository.findIdsToCancelAtArchive(leagueId, now), now, principal.id());`, then return `new ArchivedLeague(saved, cancelled.size())`.
  - The flush comment `:235-236` gains: `The sweep comes after it: games are locked after the owner row, in id order, by core.`
- `J:league/competition/controller/LeagueController.java:212-221`: `ArchivedLeague archived = leagueService.archiveLeague(leagueId, principal); return new ArchiveLeagueResponseGraphQLDto(toLeagueDto(archived.league()), archived.cancelledGameCount());`.
- `J:league/competition/controller/dto/ArchiveLeagueResponseGraphQLDto.java`: `(LeagueGraphQLDto league, int cancelledGameCount)`.
- SDL `G:league/league.graphqls`:
  - `ArchiveLeagueResponse` `:245-247` gains `cancelledGameCount: Int!` with D7's doc.
  - The `archiveLeague` doc `:417-433` gains, after the revoke sentence (the **only** SDL sentence that states PD-1; DS-I1): `Cancels the League's upcoming games in the same transaction: every SCHEDULED game starting after the archive, whether or not a result was reported on it; an early report stays on the cancelled game, unconfirmed. Their players get no message per game (members are told once). Games in progress, played, already cancelled, and past games that never started are left as they are; unconfirmed results stay unconfirmed and do not count in standings. If one of those games stays locked by another write for longer than the database lock timeout, the archive fails with a top-level error and nothing changes. A second call on an archived League changes nothing and returns cancelledGameCount 0.`
- Tests: `LeagueServiceImplTest`, `LeagueControllerGraphQlTest`, `ArchiveClosesTheBooksIntegrationTest` (create, with its fixture), `LeagueGameViewerCanIntegrationTest` (F21c).

**Interfaces:**
- Consumes T1's `cancelForOwnerArchive` and T2's `findIdsToCancelAtArchive`.
- Produces `ArchivedLeague` and the `books()` fixture.

- [ ] **Step 1: Failing tests**
```java
// LeagueServiceImplTest.ArchiveRevokes (constructor gains both mocks; rename the nested class ArchiveClosesTheBooks)
// extend archive_flushesOwnerBeforeRevokes_withOneInstant (:443): InOrder(leagueRepository, invitationRepository,
//   inviteLinkRepository, gameResultRepository, gameLifecycleService): saveAndFlush → revokePendingForOwner →
//   revokeActiveForOwner → findIdsToCancelAtArchive(LEAGUE_ID, now) → cancelForOwnerArchive(ids, now, CREATOR_ID);
//   one Instant across all four
@Test void archive_cancelsTheUpcomingGames_andReportsTheirCount() { /* ids [3,4] → core returns [3] → cancelledGameCount 1 */ }
@Test void archive_handsCoreExactlyTheIdsOfTheScalarQuery() {
  /* findIdsToCancelAtArchive → [3, 4]; verify cancelForOwnerArchive(List.of(3L, 4L), now, CREATOR_ID).
     LeagueServiceImpl gets no GameRepository, so it cannot load a Game before core's lock (F10) */ }
@Test void archive_alreadyArchived_cancelsNothing_countZero() { /* extends archive_alreadyArchived_revokesNothing (:470): verifyNoInteractions(gameResultRepository, gameLifecycleService) */ }
@Test void archive_deniedCaller_cancelsNothing() { /* assertAllowed(ARCHIVE) throws → no repository or core interaction */ }
@Test void archive_neverCallsTheGatedCancel() { /* verify(gameLifecycleService, never()).cancelGame(any(), any(), any()) */ }
// LeagueControllerGraphQlTest
@Test void archiveLeague_returnsCancelledGameCount() { /* service returns ArchivedLeague(league, 2) → ArchiveLeagueResponse.cancelledGameCount 2 */ }
// ArchiveClosesTheBooksIntegrationTest (books() fixture, File map)
@Test void archive_cancelsEveryUpcomingGame_reportedOrNot() {
  /* count 2; upcoming and upcomingReported CANCELLED; upcomingConfirmed FINALIZED, pastUnreported SCHEDULED,
     pastReported SCHEDULED, cancelledBefore CANCELLED */ }
@Test void archive_leavesTheEarlyReportOnTheCancelledGame_unconfirmed() {
  /* upcomingReported: the game_result row still exists, reported_at set, confirmed_at null (the sweep writes no game_result) */ }
@Test void archive_unconfirmedResultsStayUnconfirmed() { /* pastReported: confirmed_at null, game SCHEDULED */ }
@Test void archive_sendsNoGameCancelledNotificationForTheGamesItCancels() {
  /* awaitNoIncompletePublications; both captains: no GameCancelledNotification whose game.id = upcoming
     (they have one for cancelledBefore, which shows the per-game path still works) */ }
@Test void archive_openGamePageReceivesGameCancelledEvent() { /* subscription on upcoming, as CoreCancelGameIntegrationTest:218 */ }
@Test void archive_calendarFeedShowsTheGameCancelled() { /* the league feed's VEVENT for upcoming: STATUS:CANCELLED and "Cancelled: " (IcalFeedIntegrationTest's feed helper) */ }
@Test void archive_cancelledGameIsNotReminded() {
  /* an extra game starting in 1 h; before archive LeagueGameReminderService.findDueGameIds(now) contains it; after, not */ }
@Test void archive_standingsAreUnchanged_cancelledAndUnconfirmedGamesDoNotCount() {
  /* guard (R8): one past game confirmed before the archive; Season.standings before == after; the cancelled game and the
     unconfirmed results are in neither */ }
@Test void archive_twice_secondCancelsNothing() { /* second call: ArchiveLeagueResponse, count 0, statuses unchanged */ }
// LeagueGameViewerCanIntegrationTest (F21c): the four archived tests (:228-251, :384) move onto a game a day in the past
// (seedGame gains a start overload). Each must fail when D6 of A2b-1 is reverted (Step 4).
```
- [ ] **Step 2: RED.** Make the signature changes: `ArchivedLeague` returned with count 0, the constructor parameters unused, the DTO field. Then run `./gradlew test --tests "*.LeagueServiceImplTest" --tests "*.LeagueControllerGraphQlTest" --tests "*.ArchiveClosesTheBooksIntegrationTest" --tests "*.LeagueGameViewerCanIntegrationTest" 2>&1 | tee .superpowers/sdd/plan-A2b2/t3a-red.log`. Expected:
  - The InOrder test and `archive_cancelsTheUpcomingGames_…` fail.
  - The controller test fails on the count.
  - The integration tests fail: the games stay SCHEDULED, there is no subscription event, the feed shows CONFIRMED, and the game is due for a reminder.
  - `archive_handsCoreExactlyTheIds…` fails: core is never called.
  - Guards that pass: `archive_alreadyArchived_…`, `archive_deniedCaller_…`, `archive_neverCallsTheGatedCancel`, `archive_leavesTheEarlyReport…`, `archive_unconfirmedResultsStayUnconfirmed`, `archive_sendsNoGameCancelled…` (vacuous until GREEN), `archive_standings…`, and the moved viewer-can tests.
- [ ] **Step 3: Implement; GREEN.** Run the Step 2 command plus `--tests "*.ArchiveCompetitionRaceIntegrationTest" --tests "*.ArchiveJoinRaceIntegrationTest" --tests "*.ArchiveUpdateRaceIntegrationTest" --tests "*.ArchivedCompetitionFreezeIntegrationTest" --tests "*.ArchivedWriteFreezeIntegrationTest" --tests "*.ArchiveRevokesInvitesIntegrationTest" --tests "*.LeaguePersonaJourneyIntegrationTest" --tests "*.CoreCancelGameIntegrationTest" --tests "*.GameLockConcurrencyIntegrationTest"`, then the full suite. **Stop gate:** commit nothing and report BLOCKED with the log if any A2b-1 race row changes its answer or deadlocks, or if an existing test outside F21 breaks for a reason other than "the archive now cancels a game it used to leave". For any such test, the report names it and says why its new expectation is right.
- [ ] **Step 4: Mutation checks:**
  - (a) Call `gameLifecycleService.cancelGame(id, null, principal)` per id instead: `archive_sendsNoGameCancelled…` fails.
  - (b) The PD-1 flip (`ARCHIVE_CANCELS` with the `not exists` term): `archive_cancelsEveryUpcomingGame_reportedOrNot` and `archive_leavesTheEarlyReport…` fail (the flip set). Revert.
  - (c) Revert A2b-1 D6 (`GameResultServiceImpl.computeLeagueGameCapabilities`'s archived filter): the moved viewer-can tests fail.
- [ ] **Step 5: Commit** `feat(leagues): archiving a league cancels its upcoming games, locked in id order, with no message per game`.

### Task 3b: The archive's races, through the real services (R3, R4; D3)

**Seat:** `database-reviewer`. **Tier:** most capable. **Skills:** `postgres-patterns`, `springboot-test-driven-development`.

**Files:** tests only. `T:integration/ArchiveCompetitionRaceIntegrationTest` (new rows, `upcomingGame(Competition)`, the A2b-1 fixture note) and `T:integration/ArchiveRaceSupport` (the constants and Javadoc sentence in the File map).

**Interfaces:** consumes Task 3a's sweep. Produces `GAMES_IN_ID_ORDER_LOCK`, `GAME_INSERT`, `upcomingGame(Competition)`.

**RED for a test-only task** (DS-M9). The rows are written against Task 3a's code. Each row's RED is shown by reverting Task 3a's sweep (the two lines in `archiveLeague` that read the ids and call core) or by the mutation the row names; the report records both runs. With the sweep reverted, no row below passes.

- [ ] **Step 1: Tests**
```java
// ArchiveCompetitionRaceIntegrationTest (new rows; existing rows unchanged, see Step 2)
@Test void scheduleInFlight_archiveWaitsBehindItsShareLock_thenCancelsTheNewGame() {
  // Owed from #176. createScheduledGame is REQUIRES_NEW, so it cannot be a holder: a third transaction holds the
  // season row, which the game insert's FK check needs.
  // gate = GameRowLockGate.holding(tm, jdbc, "season", () -> jdbc.queryForObject("select id from season where id = ? for update", Long.class, seasonId))
  // hold → submit W1: admin createScheduledGame (start +3 days) → awaitWaiterOn(GAME_INSERT)   (W1 holds the league share lock)
  //      → submit W2: admin archiveLeague → awaitWaiterOn(LEAGUE_UPDATE)                     (W2 queued behind W1)
  //      → release → W1 "CreateScheduledGameResponse", W2 "ArchiveLeagueResponse"; the new game CANCELLED; count 1
  // W1's GraphQL call must finish within the tester's 5 s after release; it does in the normal path (DB review 8).
}
@Test void rescheduleInFlight_intoTheFuture_archiveWaitsOnTheLeague_thenCancelsTheGame() {
  // waiterBehind(holder: leagueScheduleService.rescheduleGame(gameId, +3 days, admin), waitSite: LEAGUE_UPDATE,
  //   waiter: admin archiveLeague) → "ArchiveLeagueResponse"; start_date = the new instant; game CANCELLED
}
@Test void reportInFlight_onAnUpcomingGame_archiveWaitsOnTheLeague_thenCancelsIt() {
  // holder: gameResultService.reportWithScore(upcomingGameId, …, homeCaptain); waitSite LEAGUE_UPDATE; waiter archive
  // → "ArchiveLeagueResponse"; game CANCELLED; the result row stays, unconfirmed (PD-1; in the flip set)
}
@Test void archiveInFlight_rescheduleOfAGameItCancels_waitsOnTheLeague_thenGetsLeagueArchived() {
  // waiterBehind(holder: leagueService.archiveLeague (holds the league and the upcoming game), waitSite: LEAGUE_SHARE_LOCK,
  //   waiter: admin rescheduleGame on the upcoming game) → "LeagueArchivedError"; game CANCELLED; start unchanged.
  // No assertGameRowFree probe: the holder itself holds the game. The wait site alone proves the waiter never reached it.
}
@Test void startGameInFlight_onAnUpcomingGame_archiveWaitsOnTheGame_thenLeavesItInProgress() {
  // One core write A2b-3 has not gated. waiterBehind(holder: gameLifecycleService.startGame(upcomingGameId, now, principal(admin)),
  //   waitSite: GAMES_IN_ID_ORDER_LOCK, waiter: admin archiveLeague) → "ArchiveLeagueResponse"; game IN_PROGRESS; count 0.
  // The core writer takes no league lock, so the archive waits on the game; the row pins "decides from the locked rows".
}
@Test void batchScoreEditInFlight_acrossTwoUpcomingGames_archiveWaitsHoldingNoGame() {
  // DB-I2: the one row that depends on id order. Two upcoming games lo < hi by id.
  // gate = new GameRowLockGate(tm, gameRepository, jdbc, lo).hold()            (a raw lock on the lower id)
  // submit W1: admin updateGameParticipants({ teamInstances: … one team instance of each game … })
  //   (GameParticipantServiceImpl.updateTeamInstances :419-426 locks both in id order; it waits on lo, holding nothing)
  // submit W2: admin archiveLeague (its locked select also waits on lo, holding nothing)
  // awaitWaitersOn(GAMES_IN_ID_ORDER_LOCK, 2); probe before release: assertGameRowFree(tm, gameRepository, jdbc, hi)
  //   (with id order, hi is free; with any other order the archive already holds hi and the probe fails)
  // release → W1 "UpdateGameParticipantsResponse", then W2 "ArchiveLeagueResponse" with cancelledGameCount 2; no 40P01
}
@Test void archive_upcomingGameLockedPastLockTimeout_failsWholly_nothingChanged() {
  // DB-I1. ~10 s. Create an invite link first. GameRowLockGate(tm, gameRepository, jdbc, upcomingGameId).hold().
  // On a pool thread, archive through a tester whose timeout outlasts the lock wait:
  //   admin.tester().mutate().responseTimeout(Duration.ofSeconds(20)).build()
  // Keep the gate held until that call has returned; only then release().
  // The response: a top-level error and archiveLeague null. Record its classification (expected INTERNAL_ERROR).
  // Nothing of the archive remains: league ACTIVE; game SCHEDULED; the invite link active; season ACTIVE;
  //   no event_publication row for LeagueArchivedEvent. (Task 5 adds: after awaitNoIncompletePublications, nobody has a
  //   LeagueArchivedNotification.)
}
@Test void archive_upcomingGameLockedPastLockTimeout_serviceThrowsLockTimeout() {
  // DB-I1 step 5, the service-level twin (a few lines; ~10 s): hold the game as above; on a pool thread
  // leagueService.archiveLeague(leagueId, principal(admin)) → future.get(20 s) throws ExecutionException whose cause chain
  // holds a PessimisticLockingFailureException with SQLState 55P03; then release; league ACTIVE.
}
```
- [ ] **Step 2: Revisit A2b-1's race fixtures** (plan-A2b1 Later 1).
  - **What to add.** The class Javadoc of `ArchiveCompetitionRaceIntegrationTest` gains: `The sweep cancels only games starting after the archive. The A2b-1 rows start a day in the past, so a holding archive never locks their game, and assertGameRowFree stays a valid probe.`
  - **Why the past games matter.** `archiveInFlight_reportWithScore_…`, `archiveInFlight_confirm_…` and `archiveInFlight_forfeit_…` keep their past games. With an upcoming game, the holder would lock it and the probe would fail for the wrong reason.
  - **The two in-flight rows.** `reportInFlight_archiveWaits_…` and `rescheduleInFlight_archiveWaits_newStartLands_…` (two days in the past) stay unchanged.
  - **The check.** The full class must stay green.
- [ ] **Step 3: RED by reverting the sweep** (`t3b-red.log`): revert Task 3a's two sweep lines in the working tree only, run `./gradlew test --tests "*.ArchiveCompetitionRaceIntegrationTest" 2>&1 | tee .superpowers/sdd/plan-A2b2/t3b-red.log`, then restore them (no commit of the revert; never `git stash`). Expected:
  - `scheduleInFlight_…`, `rescheduleInFlight_intoTheFuture_…`, `reportInFlight_onAnUpcomingGame_…` and `archiveInFlight_reschedule…` end SCHEDULED.
  - `startGameInFlight_…` and `batchScoreEditInFlight_…` fail at `awaitWaiterOn` / `awaitWaitersOn`: the archive touches no game.
  - Both lock-timeout rows fail: the archive succeeds at once.
  - Every A2b-1 row passes.
- [ ] **Step 4: GREEN** on Task 3a's code: `./gradlew test --tests "*.ArchiveCompetitionRaceIntegrationTest" --tests "*.ArchiveJoinRaceIntegrationTest" --tests "*.GameLockConcurrencyIntegrationTest" --tests "*.GameRepositoryLockSqlTest" 2>&1 | tee .superpowers/sdd/plan-A2b2/t3b.log`, then the full suite. **Stop gate:** commit nothing and report BLOCKED with the log if any of these happens:
  - Any race row deadlocks (`40P01`).
  - `awaitWaiterOn` times out on the branch.
  - The archive in `startGameInFlight_…` fails instead of skipping the game.
  - The probe in `batchScoreEditInFlight_…` fails.
  - Any A2b-1 race row changes its answer.
- [ ] **Step 5: Mutation checks** (each on Task 3a's code, reverted after):
  - (a) Move the id query before `league.setStatus(ARCHIVED)`: `scheduleInFlight_…` and `rescheduleInFlight_intoTheFuture_…` fail (cancelled 0). *Corrected after Task 3b (T3b-M3):* moving the sweep or the id query before `saveAndFlush` only (after `setStatus`) fails no race row, because Hibernate flushes the already-dirty league before the native id query, so the league UPDATE and its row lock still come first; the SQL is the same as the real code's. The explicit `saveAndFlush` is what keeps the invitation and invite-link revokes behind the league lock, and `LeagueServiceImplTest`'s in-order test pins it.
  - (b) Load the games with `gameRepository.findAllById(ids)` before calling core (temporarily giving `LeagueServiceImpl` the repository): `startGameInFlight_…` fails (stale SCHEDULED instance; the archive overwrites IN_PROGRESS or throws).
  - (c) The PD-1 flip: `reportInFlight_onAnUpcomingGame_…` fails (the flip set).
  - (d) (DB-I2's check (f)) In `cancelForOwnerArchive`, lock with `findWithLockById` over the ids in descending order: `batchScoreEditInFlight_…`'s probe fails, or the run deadlocks (DB-I2).
- [ ] **Step 6: Commit** `test(leagues): pin the archive's races with scheduling, result writes, core game writes and lock timeouts`.

### Task 4: Archiving a league completes its running seasons quietly (D4, PD-3)

**Seat:** `design`. **Tier:** standard.

**Files:**
- `LeagueServiceImpl`:
  - The constructor gains `SeasonRepository seasonRepository`.
  - After the sweep, `archiveLeague` calls `completeActiveSeasons(leagueId)`: a `private void` that loads `seasonRepository.findByLeagueIdAndStatus(leagueId, SeasonStatus.ACTIVE)` and sets each to COMPLETED, then `seasonRepository.saveAll(...)`, as `archiveGroup` does with series. No event.
  - Javadoc: `Quietly: members hear once, from the archive notification (PD-3). Loaded after the league flush, so a season the auto-completion job finished first is already COMPLETED here.`
- SDL:
  - `G:league/season.graphqls:13-17`: the `COMPLETED` line gains `, or when its League is archived (no season notification then)`, and the reopen sentence gains `(not once the League is archived)` (DS-M5).
  - The `archiveLeague` doc gains `Completes the League's ACTIVE seasons, without a season notification.`
- Tests: `LeagueServiceImplTest`, `ArchiveClosesTheBooksIntegrationTest`, `ArchiveCompetitionRaceIntegrationTest`, and the two F21 tests below.

**Interfaces:** none new.

- [ ] **Step 1: Failing tests**
```java
// LeagueServiceImplTest.ArchiveClosesTheBooks
@Test void archive_completesActiveSeasonsAfterTheFlush_publishesNoSeasonEvent() {
  /* InOrder saveAndFlush → … → seasonRepository.findByLeagueIdAndStatus(LEAGUE_ID, ACTIVE); both seasons COMPLETED;
     ArgumentCaptor on publishEvent: no SeasonStatusChangedEvent */ }
@Test void archive_alreadyArchived_touchesNoSeason() { /* verifyNoInteractions(seasonRepository) */ }
// ArchiveClosesTheBooksIntegrationTest
@Test void archive_completesEveryActiveSeason_andNobodyGetsASeasonNotification() {
  /* books() plus a second season starting next month; both COMPLETED; League.currentSeason null;
     admin, captains, member: no SeasonStatusChangedNotification */ }
// ArchiveCompetitionRaceIntegrationTest
@Test void seasonAutoCompleteInFlight_archiveWaits_thenSucceeds() {
  // season with endDate two days ago; waiterBehind(holder: seasonService.autoCompleteSeason(seasonId, Instant.now()),
  //   waitSite: LEAGUE_UPDATE, waiter: admin archiveLeague) → "ArchiveLeagueResponse" (not a top-level error); season COMPLETED
}
@Test void archiveInFlight_seasonAutoComplete_waitsOnTheLeague_thenSkips() {
  // DB-M4, the other order. season with endDate two days ago; waiterBehind(holder: leagueService.archiveLeague(leagueId, principal(admin)),
  //   waitSite: LEAGUE_SHARE_LOCK, waiter: seasonService.autoCompleteSeason(seasonId, Instant.now()) on the pool thread, its boolean
  //   as the answer) → "false"; season COMPLETED (by the archive); after awaitNoIncompletePublications nobody has a
  //   SeasonStatusChangedNotification
}
// Breaks on purpose (F21a): LeagueScheduledJobsIntegrationTest.pastEndDate_archivedLeague_staysActive_andNobodyIsNotified
//   → pastEndDate_archivedLeague_completedAtArchive_andTheJobSkipsIt: COMPLETED right after the archive, and no
//   SeasonStatusChangedNotification; then UPDATE season SET status = 'ACTIVE' (SQL) so A2b-1's job skip stays pinned:
//   job.execute twice → still ACTIVE, still no SeasonStatusChangedNotification
// Breaks on purpose (F21b): ArchivedCompetitionFreezeIntegrationTest.setSeasonStatus_archived_admin_returnsLeagueArchivedError_statusUnchanged
//   asks for status: ACTIVE (the season is COMPLETED by the archive) and asserts it stays COMPLETED
```
- [ ] **Step 2: RED** (`t4-red.log`; the Step 1 classes plus `LeagueScheduledJobsIntegrationTest` and `ArchivedCompetitionFreezeIntegrationTest`). Expected:
  - The service test fails: no season query.
  - The integration test fails: the seasons stay ACTIVE.
  - The two rewritten F21 tests fail: they now expect COMPLETED.
  - `seasonAutoCompleteInFlight_…` passes: no season is touched by the archive yet. That makes it a guard; Step 5 (b) makes it bite.
  - `archiveInFlight_seasonAutoComplete_…` fails: the season stays ACTIVE (the job skips, and the archive does not complete it yet).
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 tests plus `--tests "*.SeasonServiceImplTest" --tests "*.SeasonAutoTransitionJobTest" --tests "*.LeagueCompetitionIntegrationTest"`, then the full suite.
- [ ] **Step 5: Mutation checks:**
  - (a) Publish `SeasonStatusChangedEvent` per season: the integration test fails on the notification.
  - (b) Load the seasons before `saveAndFlush`: `seasonAutoCompleteInFlight_…` fails with a top-level error (optimistic lock at commit).
  - (c) Complete only seasons whose `startDate` has passed: the second-season assertion fails.
  - (d) In `SeasonServiceImpl.autoCompleteSeason`, move the archived check after `season.setStatus(COMPLETED)` (a temporary mutation of A2b-1's code): `archiveInFlight_seasonAutoComplete_…` fails (a top-level optimistic-lock error or a notification).
- [ ] **Step 6: Commit** `feat(leagues): archiving a league completes its active seasons without a season notification`.

### Task 5: Every member is told once that the league was archived (D5, PD-2)

**Seat:** `design`. **Tier:** standard. **Skills:** `graphql-best-practice`.

**Files:**
- `J:league/competition/event/LeagueArchivedEvent.java`: `(Long leagueId, Long archivedById, int cancelledGameCount)`. `LeagueServiceImpl:242` passes `cancelled.size()`.
- `J:notification/domain/NotificationTemplate.java`: `LEAGUE_ARCHIVED`, after `GROUP_MEMBER_REMOVED` `:19`.
- `J:notification/controller/dto/LeagueArchivedNotificationGraphQLDto.java` (create): extends `NotificationGraphQLDto`; `Long leagueId`, `Long actorId`, `int cancelledGameCount` (mirror `LeagueMemberRemovedNotificationGraphQLDto`).
- `NotificationToNotificationGraphQLDto`: a `case LEAGUE_ARCHIVED` beside `LEAGUE_MEMBER_REMOVED` `:120-126`, with `cancelledGameCount` from `longOrNull(...)`, defaulting to 0 when absent.
- `GraphQLConfig` `:279-337`: the resolver case and import.
- SDL `G:league/notification.graphqls`: D5's type after `:92`.
- `LeagueNotificationController`: `@BatchMapping`s `LeagueArchivedNotification.league` (via `leagues(...)`), `.leagueName` (via `leagueNames(...)`), `.archivedBy` (via `users(...)`), mirroring `:230-248`.
- `LeagueNotificationFanoutListener`: `@ApplicationModuleListener public void on(LeagueArchivedEvent event)`. It publishes `requests(LEAGUE_ARCHIVED, recipients.leagueMembers(event.leagueId()), event.archivedById(), tokens)`, where `tokens = withActor("leagueId", event.leagueId(), event.archivedById())` plus `cancelledGameCount`. Source label `"league " + id`. Javadoc: `Current members minus the archiving admin (PD-2); members are told here, not per cancelled game.`
- `SchemaConventionsTest.LEAGUE_GROUP_OWNER_FIELDS`: `Map.entry("LeagueArchivedNotification.league", "GATED")`.
- SDL `archiveLeague` doc: `Every current member except the archiving admin gets one LeagueArchivedNotification, after commit.`
- Tests: the listener, converter, controller, conventions and integration classes below; `LeagueChatRoomSyncListenerTest:223, 243` constructor calls gain `, 0`.

**Interfaces:** produces `NotificationTemplate.LEAGUE_ARCHIVED` and `LeagueArchivedNotification`.

- [ ] **Step 1: Failing tests**
```java
// LeagueNotificationFanoutListenerTest
@Test void leagueArchived_notifiesEveryCurrentMemberButTheArchiver_once() {
  /* leagueMembers(10L) → {ADMIN, 2L, 3L}; event(10L, ADMIN, 4) → two requests, LEAGUE_ARCHIVED,
     tokens {leagueId 10, actorId ADMIN, cancelledGameCount 4} */ }
@Test void leagueArchived_onlyTheArchiverIsAMember_publishesNothing() { }
@Test void leagueArchived_usesLeagueMembersNotGameRosters() { /* verify(recipients, never()).gameRosters(any()) */ }
// NotificationToNotificationGraphQLDtoTest
@Test void leagueArchived_mapsLeagueActorAndCount() { /* Integer tokens (JSONB) → Long ids, int count */ }
// LeagueNotificationControllerGraphQlTest
@Test void leagueArchivedNotification_resolvesLeagueNameArchivedByAndCount() { }
@Test void leagueArchivedNotification_leagueNullWhenUnreadable_nameStillResolves() { }
// SchemaConventionsTest: everyLeagueGroupOrOwnerTypedFieldIsClassified (:191) and
//   everyImplementerOfAnExplicitlyResolvedTypeIsReturnedForSomeDto (:876) cover the new type once its SDL exists
// LeagueServiceImplTest
@Test void archive_publishesLeagueArchivedEventWithTheCancelledCount() { /* core returns [3, 4] → event(LEAGUE_ID, CREATOR_ID, 2) */ }
// ArchiveClosesTheBooksIntegrationTest
@Test void archive_everyMemberButTheArchiverGetsOneLeagueArchivedNotification() {
  /* a fourth user who joined and left before the archive; after awaitNoIncompletePublications:
     member, homeCaptain, awayCaptain: exactly one LeagueArchivedNotification { leagueName, cancelledGameCount: 2, archivedBy { id } = admin };
     admin: none; the departed user: none */ }
@Test void archive_frozenResultCaptain_getsNothingElse() {
  /* homeCaptain (reported upcomingReported and pastReported): the archive adds exactly one notification */ }
// ArchiveCompetitionRaceIntegrationTest.archive_upcomingGameLockedPastLockTimeout_failsWholly_nothingChanged (Task 3b) gains:
//   after awaitNoIncompletePublications, the member has no LeagueArchivedNotification (rolled back → nobody told)
// LeagueNotificationIntegrationTest
@Test void notificationEventsSubscriber_receivesLeagueArchived_withResolvedTypename() { /* the :306 pattern */ }
```
- [ ] **Step 2: RED.** The event gains the field, passed as 0. The listener handler, DTO, converter case, resolver case and SDL are not added yet. The converter and DTO need the enum constant to compile, so the constant is added in RED with a converter case that throws `UnsupportedOperationException`. Run `t5-red.log`. Expected:
  - The listener tests fail: no handler.
  - The converter test fails: the throw.
  - The controller tests fail: no type.
  - The integration tests fail: no notification.
  - The count test fails on 0.
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 classes plus `--tests "*.LeagueChatRoomSyncListenerTest" --tests "*.LeagueChatSyncIntegrationTest" --tests "*.NotificationIntegrationTest" --tests "*.SchemaConventionsTest"`, then the full suite. Any existing test that counts a member's notifications after an archive gains the one `LeagueArchivedNotification`, and the report names each.
- [ ] **Step 5: Mutation checks:**
  - (a) Pass `null` as the actor: the admin gets one, and the integration test fails.
  - (b) Use `recipients.gameRosters` per cancelled game: `leagueArchived_usesLeagueMembers…` fails, and so does the member assertion.
  - (c) Drop the resolver case: `everyImplementerOfAnExplicitlyResolvedType…` and the subscription test fail.
  - (d) Drop the `LEAGUE_GROUP_OWNER_FIELDS` entry: `everyLeagueGroupOrOwnerTypedFieldIsClassified` fails.
  - (e) Publish the event before the flush: delivery does not change, because Modulith delivers after commit either way, so no delivery-timing test fails. *Found in Task 5:* the count tests and Task 4's ordering test do fail, because the cancelled count exists only after the sweep and an event published earlier carries 0. Keep the event where it is.
- [ ] **Step 6: Commit** `feat(leagues): every member is told once that the league was archived and its upcoming games cancelled`.

### Task 6: Admins can see what archiving would do (D6)

**Seat:** `design`. **Tier:** standard. **Skills:** `graphql-best-practice`, `cerbos-patterns`.

**Files:**
- `J:league/competition/service/dto/LeagueArchivePreview.java` (create): `public record LeagueArchivePreview(int gamesToCancelCount, int unconfirmedResultCount, int unreportedPastGameCount, int activeSeasonCount) {}` (DS-M1).
- `LeagueService`: `Map<Long, LeagueArchivePreview> archivePreviews(Set<Long> leagueIds, PlaygroundPrincipal principal);` Javadoc: `An entry for each ACTIVE league the principal may archive; none for an anonymous principal. Unlocked and advisory: archiveLeague decides again under its locks.`
- `LeagueServiceImpl.archivePreviews` (`@Transactional(readOnly = true)`):
  - An anonymous principal returns `Map.of()` with no Cerbos call (the `administrableLeagueIds` guard `:320-322`).
  - The allowed ids come from `allowedLeagueIds(activeIds, principal, PlaygroundResourceAction.ARCHIVE)`, where `activeIds` are the ACTIVE ones among `leagueRepository.findByIdIn(leagueIds)`. The helper `:326-346` gains an overload taking the loaded leagues, so they are not loaded twice.
  - **When `allowed` is empty, return `Map.of()` before either query** (DB-M6). *Corrected in Task 6's review:* an empty native `in ()` does run on this stack and returns nothing, so the guard is there to skip two pointless queries, not to avoid an error.
  - The counts come from `gameResultRepository.countArchivePreview(allowed, Instant.now())`, with seasons from `seasonRepository.findByLeagueIdInAndStatus(allowed, ACTIVE)`. A league missing from the count rows gets zeros.
- `J:league/competition/controller/dto/LeagueArchivePreviewGraphQLDto.java` (create): a record with the four ints.
- `LeagueController`: `@BatchMapping(typeName = "League", field = "archivePreview")` beside `viewerIsAdmin` `:387`, the same principal handling. A league absent from the map → `null` (a `HashMap` loop, per `CLAUDE.md`'s `toMap` rule).
- SDL `G:league/league.graphqls`: D6's field on `League` (after `viewerIsAdmin` `:116-121`) and the type.
- Tests: `LeagueServiceImplTest`, `LeagueControllerGraphQlTest`, `ArchiveClosesTheBooksIntegrationTest`.

**Interfaces:** consumes T2's `countArchivePreview`. Produces `League.archivePreview`.

- [ ] **Step 1: Failing tests**
```java
// LeagueServiceImplTest @Nested ArchivePreviews
@Test void admin_activeLeague_returnsTheCounts() { /* count row (1, 2, 3) + one ACTIVE season → (1, 2, 3, 1) */ }
@Test void leagueWithNoGames_returnsZeros() { }
@Test void notAllowedToArchive_returnsNothing_countsNeverQueried() { /* isAllowedMany denies ARCHIVE → verifyNoInteractions(gameResultRepository, seasonRepository) (the empty-set guard) */ }
@Test void archivedLeague_returnsNothing_noCerbosRequestForIt() { }
@Test void anonymous_returnsNothing_noCerbos() { }
@Test void batch_oneCerbosCallOneCountQueryOneSeasonQuery() { /* three leagues */ }
@Test void checksTheArchiveAction() { /* ArgumentCaptor: every PermissionActionsOnResource action is ARCHIVE */ }
// LeagueControllerGraphQlTest
@Test void archivePreview_mapsTheCounts() { }
@Test void archivePreview_nullWhenTheServiceOmitsTheLeague() { }
// ArchiveClosesTheBooksIntegrationTest
@Test void archivePreview_admin_reportsWhatTheArchiveThenDoes() {
  /* books(): gamesToCancelCount 2 (upcoming, upcomingReported), unconfirmedResultCount 1 (pastReported),
     unreportedPastGameCount 1 (pastUnreported), activeSeasonCount 1; then archive → cancelledGameCount == gamesToCancelCount
     (R5 parity). In PO-A2b2-7's flip set: flipped, 1, 2, 1, 1 */ }
@Test void archivePreview_orgAdminWhoIsNotAMember_seesIt() { }
@Test void archivePreview_memberCaptainAndStranger_null() { /* the stranger on a PUBLIC league */ }
@Test void archivePreview_afterArchive_null() { }
```
- [ ] **Step 2: RED.** Declare the service method returning `Map.of()`, the DTO, and the SDL field with a resolver returning nulls, so the schema loads. Run `t6-red.log`. Expected:
  - The counting tests fail.
  - `notAllowed…`, `archivedLeague…`, `anonymous…` and the null integration tests pass vacuously; they must still pass at GREEN.
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 tests plus `--tests "*.SchemaConventionsTest" --tests "*.LeagueRuleZeroIntegrationTest"`, then the full suite.
- [ ] **Step 5: Mutation checks:**
  - (a) `ARCHIVE` → `READ`: `checksTheArchiveAction` and `archivePreview_memberCaptainAndStranger_null` fail.
  - (b) Drop the ACTIVE filter: `archivedLeague…` and `archivePreview_afterArchive_null` fail.
  - (c) Count upcoming games with a hand-written predicate that leaves out reported games instead of `ARCHIVE_CANCELS`: the parity test fails (1 against 2).
  - (d) Drop the empty-set guard: `notAllowedToArchive_…` fails.
- [ ] **Step 6: Commit** `feat(leagues): admins can see what archiving a league would cancel and leave unfinished`.

### Task 7 [T7]: Archiving a group cancels its upcoming games (D9) — NOT to be implemented without the product owner's explicit yes

> **Gate.** Do not start this task without the product owner's explicit yes to PO-A2b2-10, recorded in `.superpowers/sdd/plan-A2b2/progress.md`. If there is no yes when Tasks 1–6 are done, skip it: run Task 8 with its "without Task 7" counts, ship the PR without it, and move it to Later 12. Nothing in Tasks 1–6 or Task 8 depends on it.

**Seat:** `database-reviewer`. **Tier:** standard. **Skills:** `jpa-patterns`, `postgres-patterns`.

**Files:**
- `J:core/repository/GameRepository.java` (already touched in Task 1 for Javadoc): `@Query("select g.id from Game g where g.groupId = :groupId and g.gameStatus = :status and g.startDate > :after order by g.id") List<Long> findIdsByGroupIdAndGameStatusAndStartDateAfter(@Param("groupId") Long groupId, @Param("status") GameStatus status, @Param("after") Instant after);` Javadoc: `Unlocked, scalar ids for a caller that locks the games next (an archive).`
- `J:league/casual/service/impl/GroupServiceImpl.java` `archiveGroup`:
  - The constructor gains `GameRepository gameRepository, GameLifecycleService gameLifecycleService`.
  - `:209` becomes `gameSeriesRepository.findByGroupIdAndStatusOrderByIdAsc(groupId, GameSeriesStatus.ACTIVE)`, which locks the series in id order before any game.
  - After the revokes: `gameLifecycleService.cancelForOwnerArchive(gameRepository.findIdsByGroupIdAndGameStatusAndStartDateAfter(groupId, GameStatus.SCHEDULED, now), now, principal.id());`.
  - The comment at `:207-208` gains `Series are locked in id order before the games, so a materialization in flight lands first and is cancelled with the rest.`
- SDL `G:group/group.graphqls` `archiveGroup` doc `:412-421` gains `Cancels the Group's upcoming games (every SCHEDULED game starting after the archive) in the same transaction, without notifying anyone.`
- Tests: `GroupServiceImplTest`, `ArchiveClosesTheBooksIntegrationTest` (group section via `GroupTestFixtures`), `ArchiveCompetitionRaceIntegrationTest` + `ArchiveRaceSupport.SERIES_LOCK`.

**Interfaces:** consumes T1's `cancelForOwnerArchive`.

- [ ] **Step 1: Failing tests**
```java
// GroupServiceImplTest.ArchiveGroup (constructor gains both mocks)
@Test void archive_locksSeriesInIdOrder_thenCancelsUpcomingGames() {
  /* InOrder: saveAndFlush → findByGroupIdAndStatusOrderByIdAsc → revokes → findIdsByGroupId… (groupId, SCHEDULED, now)
     → cancelForOwnerArchive(ids, now, actor); findByGroupIdAndStatus never */ }
// alreadyArchived_isIdempotentNoCascadeNoEvent (:379) gains verifyNoInteractions(gameRepository, gameLifecycleService)
// ArchiveClosesTheBooksIntegrationTest
@Test void archiveGroup_cancelsItsMaterializedUpcomingGame() {
  /* createGameSeries (starts tomorrow) → member materializes tomorrow's occurrence → archiveGroup → game CANCELLED */ }
@Test void archiveGroup_afterwardsWithdrawIsRefusedAsNotScheduled() { /* withdrawFromOccurrence → GameNotScheduledError (plan-A2b1 Later 9, future games) */ }
@Test void archiveGroup_noOneIsNotified() { /* guard: no GameCancelledNotification for any member (casual cancels never notify) */ }
// ArchiveCompetitionRaceIntegrationTest
@Test void materializeInFlight_archiveGroupWaitsOnTheSeries_thenCancelsTheNewGame() {
  // waiterBehind(holder: gameFromSeriesService.createGameFromSeriesOccurrence(seriesId, tomorrow, principal(member)),
  //   waitSite: SERIES_LOCK (the archive's locked select is the only waiter), waiter: admin archiveGroup)
  //   → "ArchiveGroupResponse"; the new game CANCELLED
}
@Test void archiveGroupInFlight_materialize_waitsOnTheSeries_thenGetsSeriesEnded() {
  // waiterBehind(holder: groupService.archiveGroup(groupId, principal(admin)), waitSite: SERIES_LOCK (the materializer's
  //   findByIdForUpdate is the only waiter; DB-M5), waiter: member createGameFromSeriesOccurrence)
  //   → "GameSeriesEndedError"; no game row for that occurrence
}
```
- [ ] **Step 2: RED** (`t7-red.log`). Expected:
  - The InOrder test fails.
  - The integration test fails: the game stays SCHEDULED.
  - Withdraw succeeds.
  - Both race rows fail at `awaitWaiterOn`: today the archive's series UPDATE (`update game_series set`, which `SERIES_LOCK` does not match) waits only at the commit flush, and a held archive's series are unlocked.
  - The notification guard passes.
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 tests plus `--tests "*.ArchiveRevokesInvitesIntegrationTest" --tests "*.GameSeriesIntegrationTest" --tests "*.OccurrenceRsvpIntegrationTest" --tests "*.LeagueScheduledJobsIntegrationTest" --tests "*.ArchiveJoinRaceIntegrationTest"`, then the full suite. **Stop gate:** Task 3b's, for the group rows.
- [ ] **Step 5: Mutation checks:**
  - (a) Keep the unlocked `findByGroupIdAndStatus`: both race rows fail.
  - (b) Sweep before the series load: `materializeInFlight_…` fails (the new game is missed).
- [ ] **Step 6: Commit** `feat(groups): archiving a group cancels its upcoming games`.

### Task 8: A2b-2 ready gate (tier: cheap)

- [ ] **Step 1:** `./gradlew clean assemble -x test` → BUILD SUCCESSFUL.
- [ ] **Step 2:** `./gradlew spotlessApply && git diff --exit-code` → exit 0.
- [ ] **Step 3:** `./gradlew test 2>&1 | tee .superpowers/sdd/plan-A2b2/all.log` → all pass, including `ModularityTests` and `SchemaConventionsTest`. Record the totals.
- [ ] **Step 4: Scope checks** (`…` = `git diff main -- src/main`):
  - **Untouched paths.** `git diff main --stat -- cerbos/policies src/main/resources/db src/main/java/com/wilton/playground/league/package-info.java src/main/java/com/wilton/playground/core/package-info.java build.gradle.kts` → empty.
  - **Which variant.** State in the report whether Task 7 shipped (only with the product owner's recorded yes). The counts below are **without Task 7**, with the [T7] figure after each.
  - **Files.** `git diff main --name-status -- src/main`:
    - `A`: the File map's 5.
    - `M`: 17 Java + 3 SDL ([T7]: 18 + 4).
    - No `R` or `D`.
    - Without Task 7: `git diff main --stat -- src/main/java/com/wilton/playground/league/casual src/main/resources/graphql/group` → empty.
  - **Banned constructs.** `… | grep -nE "^\+.*(@Lock|FOR UPDATE|for update|for share|FOR SHARE|isolation\s*=|@Modifying|REQUIRES_NEW|createNativeQuery|jdbcTemplate\.update)"` → none.
  - **Queries.** `… | grep -cE "^\+.*@Query"` → 2 ([T7]: 3). `… | grep -cE "^\+.*nativeQuery = true"` → 2.
  - **Transactions.** `… | grep -nE "^\+.*Propagation.MANDATORY"` → 1.
  - **Logging.** `… | grep -nE "^\+.*log\.(trace|debug|info|warn|error)"` → exactly 1 (`cancelForOwnerArchive`), and it logs no ids: `… | grep -nE "^\+.*log\.info\(.*, ids\)"` → none.
  - **Who calls the silent cancel.** `grep -rn "cancelForOwnerArchive(" src/main` → the declaration, the implementation and `LeagueServiceImpl` ([T7]: and `GroupServiceImpl`). `grep -rn "pushAfterCommit(" src/main` → the declaration, the implementation, `publishAfterCommit`'s call, and `cancelForOwnerArchive`'s call.
  - **One switch point for PD-1.** `grep -rn "ARCHIVE_CANCELS" src/main` → the constant and its three uses (the id query, and the cancel and unconfirmed buckets of the count query) in `GameResultRepository` only; no other file restates the predicate (`grep -rn "game_status = 'SCHEDULED' and g.start_date > :now" src/main` → the `UPCOMING` constant only).
  - **No gated call from the archives.** `grep -nE "ownerArchiveGate|cancelGame\(|setSeasonStatus\(|rescheduleGame\(" src/main/java/com/wilton/playground/league/competition/service/impl/LeagueServiceImpl.java src/main/java/com/wilton/playground/league/casual/service/impl/GroupServiceImpl.java` → none.
  - **No controller reaches it.** `grep -rn "cancelForOwnerArchive" src/main/java/com/wilton/playground/*/controller` → none.
  - **One new template.** `git diff main -- src/main/java/com/wilton/playground/notification/domain/NotificationTemplate.java | grep -c "^+    [A-Z_]*,\?$"` → 1.
- [ ] **Step 5: Phase 4 greps** (`springboot-verification`): no new `System\.out\.print`, `password\s*=\s*"`, `sk-`, `api_key`.
- [ ] **Step 6: Phase 5 diff review.**
  - The archive's order is authorise → flush → revokes → ids → core lock and cancel → seasons → event.
  - Core decides from the locked rows.
  - No `Game` is loaded before core's lock.
  - The silent cancel publishes no application event.
  - The docs match D1–D7.
- [ ] **Step 7: PR description.**
  - The VERIFICATION REPORT and **"No DB change"**.
  - The client-visible table.
  - D1–D8, one line each; D9 only if Task 7 shipped.
  - The PO-A2b2-1…12 defaults, with the controller defaults marked "PO may override", and Q2 (and Q1 if Task 7 shipped). Without Task 7: "Archiving a group is unchanged in this PR; cancelling its upcoming games waits for the product owner's yes."
  - The notification line from PO-A2b2-5: today's app shows it as the generic "You have a new notification", with no link.
  - **Accepted residuals:** O-A2b2-1, -2, -3, -4, -5, -6, PO-A2b2-11 and -12.
  - **Flagged, not fixed:** the Later items.
  - No `.claudedoc` links. Mark ready only when the report says READY.

---

## W-A2b-2: Client PR

**Goal:** Commit the A2b-2 schema. This is **one PR, a schema sync only, with no new test.** Each planned client item was checked against the client; all three are covered below.

- **Archive dialog with the summary: not planned.** The client has no archive UI at all. Nothing calls `archiveLeague`, `archiveGroup` or `archiveOrganization` in `W:src`, `W:__tests__` or `W:tests` (F20). Inventing the dialog here would design a whole screen. It goes to Later 1, where it can use `League.archivePreview`.
- **Rendering `LeagueArchivedNotification`: not planned.** The client renders five core notification types and shows every other `__typename` with its generic `"You have a new notification"` (`W:src/components/notification/notification-item.tsx:85-93`, `W:messages/en.json:878-880`). That already covers every league notification type today. The new type gets the same text and breaks nothing: the query selects only `__typename`, `id`, `isRead` and `createdDate` for types without a fragment (`W:src/components/notification/actions.ts:12-18`, `W:src/lib/graphql-fragments.ts:440`). Rendering league notifications, the new one included, goes to Later 2.

**Merge order (not lockstep):** A2b-2 READY and merged → pull `../playground-backend` to `main` → W-A2b-2.
- **W-A2b-1 has not run on the client yet** (F20: `schema.graphqls` was last synced in #115, after A2a). If it still has not merged when W-A2b-2 starts, run W-A2b-1 first. Otherwise this PR's sync carries A2b-1's changes too, and Task W1's verification covers both.
- **The unmodified client keeps working** against the new backend (table).

| Backend change | Breaks the unmodified client? | Evidence | Action |
|---|---|---|---|
| `archiveLeague` behaviour ([T7] and `archiveGroup`) | No: never called | F20 | none |
| `ArchiveLeagueResponse.cancelledGameCount`, `League.archivePreview`, `LeagueArchivePreview` | No: additive, not selected | F20 | W1 |
| `LeagueArchivedNotification` | No: shown with the generic text | `W:src/components/notification/notification-item.tsx:85-93` | W1 |
| `GameCancelledEvent` pushes for swept games | No: an existing event type | `T:integration/CoreCancelGameIntegrationTest.java:218` | none |

### Task W1: Sync the schema (tier: cheap)

- [ ] **Step 1:** `git -C ../playground-backend status --porcelain -- src/main/resources/graphql` is empty, and `HEAD` equals `origin/main` after the merge.
- [ ] **Step 2:** `npm run schema:sync`.
- [ ] **Step 3: Verify.**
  - `grep -c "^type LeagueArchivedNotification implements Notification & Node" schema.graphqls` = 1.
  - `grep -c "^type LeagueArchivePreview" schema.graphqls` = 1.
  - `grep -A4 "^type ArchiveLeagueResponse" schema.graphqls | grep -c "cancelledGameCount: Int!"` = 1.
  - `grep -c "archivePreview: LeagueArchivePreview" schema.graphqls` = 1.
  - `grep -A8 "^type LeagueArchivePreview" schema.graphqls | grep -c "Count: Int!"` = 4.
  - If W-A2b-1 did not merge first: also run W-A2b-1's Step 3 union checks (plan-A2b1 W1).
  - Nothing to check for Task 7: it changes only the `archiveGroup` doc, if it shipped.
  - `git diff --stat` shows only `schema.graphqls`.
- [ ] **Step 4: Commit** `chore(schema): sync schema.graphqls with backend after A2b-2`. Commit before Step 5, because the contract tests read `HEAD:schema.graphqls`.
- [ ] **Step 5:** `npm test 2>&1 | tee /tmp/wa2b2-unit.txt` and `npx tsc --noEmit 2>&1 | tee /tmp/wa2b2-tsc.txt` → pass.

### Task W2: W-A2b-2 ready gate (tier: cheap)

- [ ] `npm run lint` and `npm run build` pass. `npx playwright test 2>&1 | tee /tmp/wa2b2-pw.txt` (bare, three browsers) passes. `git diff main --stat` shows only `schema.graphqls`.
- [ ] **PR description:** The schema is generated from backend `main` after A2b-2 (and A2b-1, if it rode along). List the client-visible changes, with "no client code calls `archiveLeague`, and the new notification shows the generic text". No `.claudedoc` links. End with the Claude Code line.

---

## Later

Each with its reason for not being here:
1. **The archive dialog with the summary** (PO-A2b2-4), using `League.archivePreview`, the PM's copy ("6 upcoming games will be cancelled…"), and **"links to each item"**: three `GameConnection` fields on `LeagueArchivePreview` (no `totalCount`). *Reason:* no archive UI exists yet (F20), and the connections are additive.
2. **Client rendering of league notifications**, `LeagueArchivedNotification` among them: copy in `messages/en.json`, link to the league, and the count. The copy must read as league-wide ("N upcoming games in <league> were cancelled"), not "your N games", because every member gets the same count (DS-M8). Until then members see the generic "You have a new notification", with no link (DS-M2). *Reason:* no league notification type is rendered today, and the client has no league screens to link to.
3. **A2b-3: core game writes on an archived league's or group's games** (scores, `updateGame`, `deleteGame`, start/end, finalize/unfinalize, cancel, rosters). It closes O-A2b2-2. Constraint carried: gate core *entry points* only, so `cancelForOwnerArchive` (internal) is not refused. *Reason:* a different module boundary, already planned as its own PR.
4. **Reminders for games the sweep does not cancel** (R11). Under the PD-1 ruling every upcoming SCHEDULED game is cancelled, so this covers only a game made upcoming after the archive by an ungated core write (O-A2b2-2), or, if PD-1 is flipped back, an upcoming game with a reported result. `LeagueGameReminderServiceImpl` filters by game status only (F5). *Reason:* a league-status filter in the reminder jobs, best decided with A2b-3.
5. **Promote and demote on an archived league, and the other exits questions** (A2c). *Reason:* PM decision 2, its own slice.
6. **Top-level errors for race losers, lock timeouts and a concurrent second archive** (O-A2b2-5). *Reason:* one `GraphQLExceptionAdvice` decision for every archive path.
7. **`viewerIsAdmin` after archive / `League.viewerCan`** (plan-A2b1 Later 10). *Reason:* that field does not exist yet.
8. **The `deleteSeason` defects** (`SeasonHasReferencedGamesError` declared and never produced; the FK `SET NULL` wipes a season's standings). *Reason:* refused on archived leagues since A2b-1; the defect is on active ones.
9. **The `createGameSeries` vs `archiveGroup` race.** *Reason:* a series created while its group is being archived. [T7] Task 7's ordered series lock would not cover a series inserted after it; a group-side gate belongs with the group freeze work. *From Task 7's review (T7-M2):* the window is milliseconds, but what it leaves is lasting: an ACTIVE series in an ARCHIVED group. The materializer never checks the group's status, so members could keep opening upcoming games from that series every week, and no sweep would ever see them. The same holds for any series that is ACTIVE in an archived group for another reason, so the fix is the group-side gate (refuse creating a series, and opening a game from one, in an archived group), not a wider lock here.
10. **Organization archive cascading to its leagues** (PM decision 3's open question). *Reason:* a product call.
11. **The `endGame` timing flake.** *Reason:* unrelated to archive.
12. **Group archive cancels upcoming group games (Task 7), if it does not ship, and a "group archived" notification** (Q1, PO-A2b2-10). *Reason:* it waits for the product owner's explicit yes. If the yes comes, schedule the notification right after Task 7, so the cancellation is not silent for long.
13. **Bounding a very large sweep** (Review Focus 3; DB-M3). *Reason:* no evidence of a need. If one is ever needed, keep one transaction and lock in ascending id slices: e.g. 1,000 ids per `findWithLockByIdInOrderByIdAsc` call inside the same transaction. Ascending slices keep the global lock order and the 65,535-parameter limit out of reach, and one transaction keeps the archive all-or-nothing. Chunking the transaction is the one shape that breaks it.
14. Carried from plan-A2b1 Later: `updatable = false` on `Game.leagueId` (6), `refreshTeamInstanceFromTeam`'s lock exception (7), Rule 0 read steps (5), who may report (11), and the A2a carry-overs (12).
15. **`hibernate.jdbc.batch_size` (and `order_updates`)** (DB-M3). With `@DynamicUpdate` the sweep's single-column UPDATEs could batch. *Reason:* an app-wide setting with effects on every flush, not this PR's to change.
16. **A one-off check of O-A2b2-4** (`TransactionSynchronizationManager.hasResource(emf)` logged in a mutation). *Reason:* accepted residual; no check in this PR.
17. **Leagues archived before this change keep their ACTIVE seasons and their SCHEDULED upcoming games** (Task 4 review, T4-M4). The sweep and the season step run only at the moment of archive, and an already-archived league returns early. *Reason:* nothing is deployed, so only local data is affected; no migration in this PR. If it ever matters, a one-off SQL update on the seasons and games of ARCHIVED leagues fixes it.
18. **A notification subscriber can lose a push, or have its socket closed, when two of its events are in flight at once** (found while debugging a Task 5 test; not caused by this plan). `NotificationEventPublisherImpl` buffers events for a user with no subscription and replays them together on connect. graphql-java's default unordered subscription delivery then calls the WebSocket handler's single-producer queue from two threads: one event is dropped silently, or the session closes with "Queue is full". Shown by a stress test: with two replayed events a push was lost in 11 to 15 of 20 sessions; with ordered delivery (`SubscriptionExecutionStrategy.KEEP_SUBSCRIPTION_EVENTS_ORDERED` set in the GraphQL context) in 0 of 20. Also to decide there: whether reconnecting clients should get the replay at all (the buffer holds up to 256 events per user who is not connected, and is never released for users who never connect), and `publish` ignoring the result of `tryEmitNext`. `LeagueNotificationIntegrationTest.liveNotificationPush_afterAnotherOperationOnTheConnection_seesCurrentRoles` is exposed to the same race. *Reason:* existing server behaviour on every notification, outside the archive; its own small PR with a test that a subscriber with two buffered events receives both.
19. **Shared integration-test helpers** (end-of-branch simplifier). `awaitNoIncompletePublications`, `seasonStatus`, `notificationTypenames` and similar private helpers are declared in about 35 integration classes, two of them this branch's; `subscribeToResultNotifications` has a fixed selection set, so the league-archived subscription test writes its pipeline out again. *Reason:* moving them to `AbstractIntegrationTest` means editing every class that declares one, which is a tidy-up of its own.

## Self-review notes

- **Spec coverage.**
  - **PM decision 4, "At the moment of archive":**
    - Future games cancelled, reported or not → D1, T3a.
    - Past unreported left as they are → D1 and a T3a assertion.
    - Unconfirmed frozen → D1, T3a, and the standings guard; an early report stays on its cancelled game (T3a).
    - Confirmed and forfeits final → D1 and the T3a assertions on `upcomingConfirmed`.
    - Chat read-only → unchanged.
    - Group series → no change unless the product owner says yes ([T7]).
  - **"Before archiving":** T6, and Later 1 for the dialog. **"How players are told":** option B, T5 (generic text in today's app; Later 2).
  - **The brief's rulings:**
    - R1 → D1. R2 → D2 and its table. R3 → D3, Global Constraints, and the T8 greps.
    - R4 → T3b's eight race rows (the owed `createScheduledGame` row is `scheduleInFlight_…`; the core writes are `startGameInFlight_…` and `batchScoreEditInFlight_…`), T4's two season rows, and [T7]'s two group rows.
    - R5 → D6, T2, T6. R6 → D7. R7 → D5 (every touch point, no V1). R8 → F7 and T3a's standings guard.
    - R9 → D9 and T7, last and gated on the product owner. R10 → nothing reverses. R11 → Later 3–11.
  - **PD-1…PD-3:** PO-A2b2-7…9, each with its switch point (`ARCHIVE_CANCELS`, the recipient expression, the `completeActiveSeasons` call). PD-1's flip set is listed in full in PO-A2b2-7, and Task 2's mutation (a) runs it.
  - **The reviews:** every finding is in "Rulings on review findings", with where it landed.
- **Re-checked after the revision.**
  - **Tasks against their tests.** T2's fixture now holds C (cancelled), K (unconfirmed on FINALIZED), H2 (unconfirmed on CANCELLED) and league P, and its counts were recomputed for both PD-1 answers (3/2/3 and 2/3/3, both summing to 8). `books()` now cancels two games, so T3a's count, T5's `cancelledGameCount: 2` and T6's preview (2, 1, 1, 1) agree with each other.
  - **Created against touched files.** `GameRepository` and `GameCancelledEvent` were added to T1's files (Javadoc), so the modified-Java count is 17 without Task 7 (18 with it). `ArchiveRaceSupport`'s constants move from Task 3 to 3b. Task 7 now uses `SERIES_LOCK` only.
  - **PD switch points.** `ARCHIVE_CANCELS` is referenced only in `GameResultRepository` (T8 grep); the SDL states PD-1 once, in `archiveLeague`'s doc; the preview's docs and field names do not depend on the PD-1 answer.
- **Interfaces between tasks.**
  - T1 produces `cancelForOwnerArchive` and `pushAfterCommit`.
  - T2 produces `UPCOMING`, `ARCHIVE_CANCELS`, `findIdsToCancelAtArchive` and `countArchivePreview`.
  - T3a consumes both and produces `ArchivedLeague` and the `books()` fixture.
  - T3b consumes T3a's sweep and produces the race constants and `upcomingGame(Competition)`.
  - T4 adds to T3a's method and to T3b's race class.
  - T5 consumes T3a's cancelled count and extends T3b's lock-timeout row.
  - T6 consumes T2's count query.
  - T7 [T7] consumes T1 only. Without it nothing in T1–T6 or T8 changes, and T8 states the counts without it.
- **Order.** T1 → T2 → T3a → T3b → T4 → T5 → T6 → (T7 only with the product owner's yes) → T8. T6 could run before T5. No task's test depends on a later task.
- **Commit greenness.**
  - T3a changes `archiveLeague`'s return type and updates its two readers (F23), and moves the viewer-can tests that would go vacuous.
  - T3b is test-only; its RED is the reverted sweep, never committed.
  - T4 rewrites the two F21 tests it breaks.
  - T5 updates `LeagueChatRoomSyncListenerTest`'s two constructor calls.
  - Every task runs the full suite before its commit.
- **Counts** (without Task 7; [T7] in brackets).
  - Main: 5 created, 17 [18] Java + 3 [4] SDL modified.
  - Queries: 2 new `@Query` in `GameResultRepository` (both native) [and 1 JPQL in `GameRepository`].
  - 0 new lock statements, 1 `MANDATORY`, 1 log statement (count only), 1 notification template.
- **Facts.** Every `path:line` above was read at backend `9a354b5d` and client `6c2f291`, including the reviews' citations this revision relies on (`LeagueMembershipServiceImpl.java:169-185`, `BatchUserResolver.java:36-54`, `GameRepositoryLockSqlTest.java:50-71`, the confirm and forfeit writers for F26). The two version-specific Spring sources in O-A2b2-4 are the database reviewer's, not re-read. The one inventory claim not re-read is marked (F25; the design review has since confirmed it).

