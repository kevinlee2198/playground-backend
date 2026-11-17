# A2b-1 plan — database review (persistence, locking, concurrency)

Reviewer seat: `database-reviewer` (PostgreSQL 18, Hibernate 7, Spring `@Transactional`, READ COMMITTED, Hikari pool 10 (default), `lock_timeout` 10 s via `connection-init-sql`). Skills loaded: `jpa-patterns`, `postgres-patterns`.
Plan: `plan-A2b1.md`. Code: backend worktree at `ba2b95a2`. Every claim below was checked against the code and V1, not against the plan's F-table. Every `path:line` the plan cites in F1–F11, F15 and the mutation table was opened; all point at the code they describe.

## Summary

The locking design is sound. The archived decision is read from the share-locked row on every path; every game-targeted write takes the league lock while holding no other row lock; no path takes a game lock and then a league lock, before or after this plan. I found no deadlock pair that this plan creates. `FOR SHARE` is the right strength and must stay what A2a ships. `game.league_id` really is insert-only.

Two things need changing before Task 1:

- O-A2b1-1 understates the exposure and argues it from a false equivalence. Accepting it is still right for A2b-1, but the residual text that goes into the PR must be corrected. The same choice comes back larger in A2b-3, so it should be decided once (DB-I1).
- One authorization fact is wrong. A plain league member **may** report a result (`game_result.yaml` grants `report` to `league_member`). The "who gets what" table, D6's member row and the Task 1 guard `report_member_sameAnswerForArchivedAndActiveLeague` are built on the opposite. The guard fails at RED and at GREEN (DB-I2).

No Critical findings. Minor items harden the pre-read, tighten Task 7, and write down what A2b-2 must keep.

## Critical

None.

## Important

### DB-I1 — O-A2b1-1: the pre-authorization league lock is broader than "the same exposure as today's game lock"; accept for A2b-1, correct the text, and decide the pre-filter before A2b-3

- **Plan:** O-A2b1-1 (l.220), D3 interleaving 4 (l.75), Task 9 Step 7's residual sentence (l.557), Review Focus 3.
- **Who can take it.** Any signed-in caller who names a league game id: game ids are sequential `bigint`s. `lockArchivedLeagueOfGame` runs as the first statement, before `LeagueGameReadGate` (`GameResultServiceImpl.java:131`, `LeagueScheduleServiceImpl.java:223, 248` are today's first statements). No request-level rate limit exists: the limiters found (`LeagueRateLimiter`, `UploadRateLimiter`, `LinkSubmissionRateLimiterImpl`, …) are per operation and run after authorization.
- **How long it is held.** It is held for the whole transaction:
  - the scalar pre-read;
  - the **game-row lock wait**. A stranger queued behind any writer of that game (another report, a core batch score edit, a `deleteGame` cascade) holds the league share for that whole wait, up to `lock_timeout` (10 s);
  - two Cerbos round trips for a stranger (`gameService.getGame` → game READ; `requireReadable` → game_result READ, `LeagueGameReadGate.java:57-70`), a third for a member (`assertGameResultAllowed`);
  - three or four primary-key reads.

  Typical hold is ~5–15 ms. Worst case is about 10 s plus that.
- **What it blocks.** Only writers of the `league` row:
  - `archiveLeague`: `saveAndFlush`, `FOR NO KEY UPDATE` (`LeagueServiceImpl.java:237`);
  - `updateLeague`: a versioned UPDATE at commit (`:217`).

  I checked every `league.set*` and `leagueRepository.save*`. Nothing else writes an existing league row: `createLeague`'s second save is its own new row, and logos live in `resource_metadata`. FK inserts (`FOR KEY SHARE`) and other gated writes (`FOR SHARE`) are not blocked.
- **Lock queue and multixact.**
  - As A2a DB-I1 established, a new `FOR SHARE` on a tuple whose xmax is a lock-only, non-exclusive multixact does not sleep. So it does not queue behind the waiting archive.
  - The archive wakes when the multixact it waited on ends. It then finds a newer multixact and waits again.
  - Starving it to `lock_timeout` needs continuous overlap for 10 s: at ~10 ms a hold, about two concurrent clients firing back to back, or ~10 queued on one contended game. That is pool-saturation territory (10 connections), where the whole API is already degraded.
  - Multixact cost is bounded by the pool. Each lock creates a multixact of at most ~10 members, one `XLOG_HEAP_LOCK` record, and dirties the league page. That is noise.
- **Why "same exposure as today's game lock" is wrong.** Today a stranger can hold one **game** row: it delays writers of that game. After this change the same request holds the **league** row against the league's admin actions, from any game of the league. A2a's share lock was taken only *after* authorization (`OwnerJoinGate` Javadoc l.52), so its holders were authorized callers. This is a new class of holder, not the same exposure.
- **Change:**
  1. Keep the default (**accept**): nothing is deployed, the harm is a retryable top-level error on archive or league edit, and the load needed is DoS-level anyway.
  2. Rewrite O-A2b1-1 with the quantification above. Drop "the same exposure as today's game lock" and say "new: unauthorized callers can now delay league-row writers; bounded by `lock_timeout`; requires sustained concurrent requests".
  3. Name the cheaper alternative instead of "authorize unlocked, then re-run": a **role pre-filter**. Before the pre-read lock, read the memoised principal attributes (`ATTR_LEAGUE_ROLES`, `ATTR_ORG_ADMIN_IDS`; `GameResultServiceImpl.java:614-622` already reads them). If the caller has no role on the game's league and is not an admin of its org, skip the league lock.
     - Why it is safe: such a caller is denied every gated action. Every grant in `game_result.yaml` (`report`/`confirm`/`dispute`/`void`) and `league.yaml` UPDATE goes through `league_member`, `league_admin` or `team_captain_for_game`, apart from the internal `system` role. These read the same memoised attributes in the same request.
     - Fail closed: if authorization passes on a path that skipped the lock, throw `IllegalStateException` (never fall back to an unlocked check).
     - Cost: one attribute lookup that is memoised and reused by the Cerbos call; no extra Cerbos call; no `Game` entity load, so D3's persistence-context argument is untouched.
     - It removes strangers and non-members from the holder set. It leaves members, who are invited people, like A2a's holders.
  4. Add to Later or A2b-3: "decide the pre-filter once for league and core game writes". A2b-3's core SPI "taken before `findWithLockById`" (Later 2) puts the same pre-authorization league lock on every core game write, including high-frequency score edits that any game participant can call.

### DB-I2 — Plain league members are authorized to report; the member parity guard and two tables are wrong

- **Plan:** "Who gets what" table l.142-148 (report/reportWithScore row, Member column: "`InsufficientLeagueRoleError` → same"; flags row, Member: "false → same"); Task 1 `report_member_sameAnswerForArchivedAndActiveLeague() { /* guard: InsufficientLeagueRoleError both */ }` (l.301); Task 1 Step 2 "the four guards pass"; D4's premise that only captains and admins learn the league is archived on result writes.
- **Evidence:**
  - `cerbos/policies/game_result.yaml`: the `report` rule allows derived roles `league_member`, `league_admin`, `team_captain_for_game`.
  - `derived_roles_league.yaml`: `league_member` is "any role on `R.attr.leagueId`, or org admin".
  - `LeaguePermissionContext.gameResultResource` (`:292-307`) sets `leagueId` and `organizationId`.
  - `CAPTAIN_OR_ADMIN` (`GameResultServiceImpl.java:74`) is only the label put into `InsufficientLeagueRoleError.requiredRole`. It is not the policy.
  - `LeagueGameViewerCanIntegrationTest.java:189` has to make a member fail by using a **private** game off both rosters.
- **Consequence.** In the shared fixture (UNLISTED league, PUBLIC game) a plain member's `reportGameResult`:
  - on the ACTIVE league reaches `requireReportable`/`doReport` and gets `ScoreNotEnteredError` (or success once scores exist);
  - on the archived league gets `LeagueArchivedError`.

  The guard fails at RED and at GREEN. Task 1's stop condition would read as a regression. The PR table would tell the product owner that members see nothing new, when they do. The member's `reportResult` flag also goes from possibly true to false in Task 6.
- **Change:**
  - Move the member parity guard to `confirmGameResult` or `disputeGameResult`, whose rules exclude `league_member`: `confirm_member_sameAnswerForArchivedAndActiveLeague` (`InsufficientLeagueRoleError` both).
  - Add `report_member_archived_returnsLeagueArchivedError` (and the ACTIVE counterpart answering `ScoreNotEnteredError`).
  - Fix the table: report/reportWithScore, Member → "state error → **`LeagueArchivedError`**"; flags row, Member → "`reportResult` may be true → all false".
  - Add one line to D4: "a plain member is authorized to report, so members learn of the archive through report; this matches A1/A2a, since the member is authorized for the action".

## Minor

### DB-M1 — Make D3 independent of F1 with a one-line post-lock check, and cite `@DynamicUpdate` in F1

- **Plan:** D2 shape (`boolean lockArchivedLeagueOfGame`), D3 "If a future change makes it mutable, this decision must be revisited", Later 6.
- **Evidence:** F1 holds. There is one writer, `GameServiceImpl.java:374`, on a new `Game`. No JPQL or native `update game`/`delete from game`. No league delete path, so the `ON DELETE SET NULL` at V1 l.1713 never fires. The core `CreateGameInput` carries no league id. F1 misses the strongest evidence: `Game` is `@DynamicUpdate` (`Game.java:33-37`), so no UPDATE ever sends `league_id` unless the field changes.
- **Change:**
  - Add `@DynamicUpdate` to F1's evidence.
  - Make the gate return what it locked, e.g. `Optional<Long> lockedLeagueId` plus the boolean, or a tiny record.
  - After `findWithLockById`, assert `Objects.equals(game.getLeagueId(), lockedLeagueId)` and throw `IllegalStateException` otherwise.

  The check costs nothing. It turns a future violation of F1 into a loud failure instead of a decision on the wrong league. Keep Later 6 (`updatable = false`) as the declarative half.

### DB-M2 — Task 7: specify the confirm test's construction, keep its game out of A2b-2's sweep, and give a schedule-side game-targeted write one race

- **Plan:** Task 7 table row 2, "copy … `waiterBehind`", Step 2's stop gate.
- **Evidence:**
  - `waiterBehind` (`ArchiveJoinRaceIntegrationTest.java:545-556`) runs `hold → submit → awaitWaiterOn → release` with no hook. The third-transaction check cannot be inserted as described.
  - If the waiter wrongly holds the game, the second gate's `hold()` throws after 5 s (`GameRowLockGate.java:131-159`). Its `close()` → `release()` → `holder.get(5 s)` then times out too, because its `findWithLockById` is still blocked behind the waiter, which is blocked behind the archive holder. That TimeoutException can mask the real failure, and the test still fails.
  - In A2b-2, `archiveLeague` will lock and cancel future games. If the fixture's game is SCHEDULED in the future, the third gate will block on the **archive holder** and the test breaks for a correct reason.
- **Change:**
  - Add a private helper `waiterBehindThenProbe(label, holderStep, waitSite, waiter, Runnable probe)` that runs `probe` between `awaitWaiterOn` and `release`.
  - The probe is `try (var g = new GameRowLockGate(…, gameId)) { assertThatCode(g::hold).as("waiter holds the game row while waiting on the league").doesNotThrowAnyException(); }`, closed before the holder is released.
  - Give the confirm game a past start date (reported, not yet confirmed), and say why in a comment.
  - Add `archiveInFlight_forfeit_waitsOnTheLeagueWithoutHoldingTheGame` with the same probe, so `LeagueScheduleServiceImpl`'s two game-targeted methods have one integration pin. The unit `InOrder` tests prove call order only, against mocks.
  - Wait bounds are otherwise sound: `awaitWaiterOn` 8 s < `lock_timeout` 10 s; in the success path the probe adds milliseconds; `NO_WAIT_SECONDS` 8 s < 10 s. The holders are within `MAX_HOLD` 30 s. Four connections at most (holder, waiter, probe, poller) against the pool of 10.

### DB-M3 — Write down in Later 1 what A2b-2 must keep for D3 to stay deadlock-free

- **Plan:** Later 1 ("Cancel future league games (in league → game order, D3)"), D3 "Rejected".
- **Evidence and interleavings:**
  1. Core batch score edits lock games in **id order** (`GameParticipantServiceImpl.java:426` → `findWithLockByIdInOrderByIdAsc`). A bulk `UPDATE game … WHERE league_id = ? AND start_date > now()` locks rows in scan order (`game_league_start_idx` is `(league_id, start_date)`). The batch holds G1 and wants G2 while the archive holds G2 and wants G1: a deadlock. The inventory (l.185) flagged this; the plan does not carry it.
  2. `createScheduledGame` is `REQUIRES_NEW` (`LeagueScheduleServiceImpl.java:137`). Called from inside a transaction that holds the league `FOR NO KEY UPDATE` (an archive), its share lock waits on its own suspended outer transaction. PostgreSQL sees no cycle, because the outer is idle in transaction, so it stalls until `lock_timeout`. The same holds for any gated method invoked from an archive-side `REQUIRES_NEW`.
  3. If A2b-2 completes active seasons at archive (Q2), it must load them **after** `saveAndFlush`. `autoCompleteSeason` loads its season before the lock (`SeasonServiceImpl.java:200`), and the job's versioned UPDATE then decides between them.
- **Change:** append to Later 1: "Lock the games to cancel with `findWithLockByIdInOrderByIdAsc` (or `select … order by id for no key update`) after the league flush, never a bulk UPDATE in index order. Call no `REQUIRES_NEW` or gated league method from the archive transaction. Load seasons after the league flush." Also note in Task 7 that A2b-2 will revisit the confirm fixture (DB-M2).

### DB-M4 — Keep `GameRepository`'s "known exceptions" sentence accurate when editing `:37`

- **Plan:** D3 last bullet (l.77), Task 1 Files.
- **Evidence:** `GameRepository.java:29-32` lists the writers that touch `game` rows without the game lock first. Among them: "season, league and group deletes update `game` rows through their `ON DELETE SET NULL`". After this plan, `deleteSeason` (`SeasonServiceImpl.java:227`) is league share → season (DELETE) → `league_team`/roster (CASCADE) → every game of the season (`SET NULL`, `FOR NO KEY UPDATE`, in `game_season_idx` order). That is consistent with league-first, and its game rows come last. Against core batch edits (id order) it is the same pre-existing unordered multi-game writer as before. The plan changes nothing there.
- **Change:** when replacing l.37, leave l.29-32 intact. Add "deleteSeason: league → season → games (FK action)" and O-A2b1-5's refresh (league → team_instance, no game lock), so the Javadoc stays the single list of exceptions.

### DB-M5 — State the A1 stop gate more precisely for the existing race tests

- **Plan:** Task 1 Step 3–4 stop gate (`GameLockConcurrencyIntegrationTest` timeouts/`40P01`).
- **Evidence:** existing holders in `GameLockConcurrencyIntegrationTest` lock the **game** row raw. With this plan each game-targeted waiter first takes the league share (no conflict) and then queues on the game exactly as before. So `awaitWaiters(n)` counts and `awaitWaitersOn` fragments are unchanged. A failure there would mean a real ordering change, which is what the stop gate wants.
- **Change:** none to the code. Add one sentence to the stop gate: "expected unchanged: the new share lock never conflicts with a raw game-row holder". An implementer then reads any change in those tests as a bug, not as flakiness.

## Checked, fine

1. **Lock order across every path (no new deadlock pair).**
   - Game-targeted writes after the plan run in this order: scalar read → league `FOR SHARE` → game `FOR NO KEY UPDATE` → `game_result` (`findWithLockById`) → team metadata/`team_instance`. Confirm adds `GameLifecycleServiceImpl` re-locking the same game (`:119`, a no-op). Void adds `GameResultFinalizationHook.beforeUnfinalize` re-locking the same `game_result` (`:42`). The audit insert's FK takes `FOR KEY SHARE` on a `team_instance`, which conflicts only with a team-instance DELETE.
   - **Core paths take no league lock.** Core cannot import league. Its hooks (`GameResultFinalizationHook`, `GameResultScoreEditAuditHook`) touch only `game_result`/audit. Core batch edits lock games in id order and take no league lock, so W (one game) and a batch never form a cycle.
   - **League-row holders take no game lock.** `archiveLeague` locks league → invitation → invite_link (`LeagueServiceImpl.java:237-241`). `updateLeague` loads the league unlocked and issues its versioned UPDATE at commit. It holds no other row lock while waiting, so a W holding the share lock never waits on it.
   - **Joins** (`OwnerJoinGate`) are share/share with W. **Leave/remove** take no league lock and write membership and `league_team` rows only.
   - **Jobs:**
     - `PreGameReminderJob` and `GameSeriesUpcomingNotificationJob` only read.
     - `InvitationExpirySweepJob` writes invitations.
     - `StandingRsvpMaterializationJob` is group-side.
     - `SeasonAutoTransitionJob` is item 6.
   - **Implicit locks:**
     - FK checks on gated inserts (season, league_player, game → league; league_team → season; roster → team/player; team_instance → game) are `FOR KEY SHARE`, compatible with `FOR SHARE` and `FOR NO KEY UPDATE`.
     - A same-transaction KEY SHARE after SHARE returns at once, as "already held".
     - The archive's UPDATE is `FOR NO KEY UPDATE`: the league's unique keys are the PK, `(organization_id, slug)` and `chat_room_id`, and the archive changes none of them (V1 l.1338-1366).
   - **Unique waits.** The roster's `league_team_roster_active_uidx` and `league_player_user_active_uidx` make same-key writers wait on each other's transaction, while both hold the share lock. Neither waits on anything the other's partner holds.
   - **`@Version`.** Season and LeagueTeam UPDATEs at commit lock only their own row.
   - **`REQUIRES_NEW`.** Both callers of `createScheduledGame` have no outer transaction: the controllers carry no `@Transactional`, and `createScheduledGames` is non-transactional (`:200-218`). So the outer holds nothing.
   - **No share-to-exclusive upgrade.** No gated path writes the league row. `League.gameDefaults` is a sealed interface of records (`GameDefaults.java:57-176`), so JSON dirty-checking does not spuriously re-save the league.
2. **Pre-read, then league lock, then game lock.**
   - `league_id` is insert-only (DB-M1 evidence). League rows are never deleted: there is no `leagueRepository.delete*`, and `organization` → `league` is `ON DELETE RESTRICT`.
   - **Game deleted between pre-read and lock.** `findWithLockById` waits on `deleteGame`'s lock (`GameServiceImpl.java:459`), then finds no row (EvalPlanQual) and answers `GameNotFoundError`. A share lock was held for nothing, for milliseconds. `deleteGame` takes no league lock, because deleting a referencing row checks nothing.
   - **League deleted (hypothetical).** The delete's `FOR UPDATE` would wait on the share holders. If it came first, the FK action nulls `league_id`, the locked load sees `null`, and the read gate answers `GameNotFound` (`LeagueGameReadGate.java:58-60`).
   - **Casual or missing game.** The JPQL scalar `select g.leagueId` returns a null value, which Spring Data maps to `Optional.empty()`, so no lock is taken. The read gate then answers not-found. `GameRepositoryTest`'s planned case pins this.
   - **No `Game` enters the persistence context before `findWithLockById`.** The precedent is `GameSeriesRepository.java:39-45`.
   - **Auto-flush.** The JPQL pre-read and the native lock run first, with nothing dirty, so neither emits a write before the lock.
3. **O-A2b1-1** — see DB-I1. I recommend accepting it, with corrected text and the pre-filter decided before A2b-3.
4. **Lock strength.** `FOR SHARE` is the only row mode that conflicts with the archive's `FOR NO KEY UPDATE` while staying compatible with other gated writes and with FK `KEY SHARE`.
   - `FOR KEY SHARE` would not block the archive (wrong).
   - `FOR NO KEY UPDATE`/`FOR UPDATE` would serialize all competition writes per league.
   - An advisory lock (`pg_advisory_xact_lock_shared`) would avoid the heap and multixact writes. But the archive would then need the exclusive advisory lock as well as its row update, and A2a's joins already rely on the row lock. That gives two mechanisms for one invariant and no status read under the lock.

   It must match A2a, since one archive `saveAndFlush` has to exclude joins and competition writes alike.
5. **Lock and remember.**
   - `lockArchivedForShare` is native, scalar and `MANDATORY` (`LeagueRepository.java:57-66`). A waiting `FOR SHARE` re-fetches the newest version under READ COMMITTED and evaluates `status = 'ARCHIVED'` on it.
   - Nothing between the lock and the `throw` ends or suspends the transaction. `GameServiceImpl.getGame` is `@Transactional(readOnly = true)` REQUIRED (`:185`), so it joins the read-write outer, as it does today before writes. Cerbos uses no transaction. There is no `REQUIRES_NEW` inside these methods.
   - Every gated service method and `autoCompleteSeason` is plain `@Transactional` (read-write), entered through Spring proxies: controllers, `self` (`LeagueScheduleServiceImpl.java:98, 211`) and the job's `seasonService`. The one exception is the non-transactional `createScheduledGames`, whose rows each run in `createScheduledGame`'s own transaction. No gated method is self-invoked.
   - The native read bypasses the persistence context, so open-in-view (on by default; `application.yaml` does not disable it) cannot serve a stale answer. If OSIV's EntityManager does reach the data fetcher, `createScheduledGames`' rows reuse the League instance from row 1, which makes today's unlocked check staler than it looks. The gate fixes that, and `archivedEntity_gatePasses_schedules` pins it.
   - `findSeasonIdsDueForCompletion` is `readOnly` and correctly takes no lock: `FOR SHARE` would fail in a read-only transaction.
6. **Season job.**
   - The candidate query `findByStatusAndEndDateBefore(ACTIVE, …)` uses `season_end_date_idx` (partial on `status = 'ACTIVE'`). The leagues load by PK. The added lock is a PK lookup. No new query or index.
   - Job vs archive: the job holds league share → season UPDATE at commit. The archive holds league `FOR NO KEY UPDATE` → invitations/links. They share only the league row, so there is no cycle.
   - Each order gives one outcome:
     - job first: the season completes and notifies once, then the archive runs;
     - archive first: the job reads ARCHIVED and returns `false`.

     There is no double notification. A2b-2 must keep "load seasons after the flush" (DB-M3).
7. **Season, team and player guards.**
   - The creates (season, league_team, league_player, roster) reach the league only through FK `KEY SHARE`, or not at all (team and roster), so the gate is their only exclusion. Placing it after the role check and before the first write is correct.
   - None of these methods dirties an entity before the gate (`SeasonServiceImpl.java:94-227`, `LeagueTeamServiceImpl.java:93-196`, `LeaguePlayerServiceImpl.java:89-267`, `GroupPlayerServiceImpl.java:53-121`).
   - The versioned updates check their own row at commit.
   - `deleteTeam`'s hard delete only runs with zero `team_instance` references (`:170-172`). `team_instance.source_team_id` has no FK (V1 l.1732).
   - `deleteSeason`'s `SET NULL` on `game.season_id` is league → game, covered by `game_season_idx` (V1 l.1724); see DB-M4.
   - Group writes vs `archiveGroup` (group → series → invitations → links, `GroupServiceImpl.java:204-219`): disjoint rows, so no cycle.
8. **Race tests.**
   - They prove the wait site. On `main` every `archiveInFlight_*` and `*InFlight_archiveWaits_*` test fails at `awaitWaiterOn`, as the plan says. I checked each: `createScheduledGame` on main inserts under `KEY SHARE` and never blocks; confirm/report/reschedule on main never touch the league.
   - With the order wrong (game, then league), only the confirm test's probe catches it. The `awaitWaiterOn` match is identical in both orders, so the probe is required and sufficient.
   - The bounds are sound (DB-M2).
9. **A2b-2.** The plan makes A2b-2 easier: once the freeze is in, no gated writer can hold a game lock while an archive holds the league. What remains is A2b-2's own ordering (DB-M3).
10. **Migrations, indexes and queries.**
    - None needed.
    - `findLeagueIdById` is a PK lookup. Spring Data maps the null value to empty, as the precedent does.
    - D6 reuses the leagues already loaded at `GameResultServiceImpl.java:500`. D7 reuses `findAllById`.
    - The only hardening is `updatable = false` (Later 6, behaviour-neutral under `@DynamicUpdate`).

## Questions for the controller

1. DB-I1: adopt the role pre-filter now (about six lines in the seven game-targeted methods, no extra Cerbos call), or record it as the decision to take with A2b-3's core SPI? My lean is to record it now and decide it with A2b-3, because the score-edit paths are where the exposure grows.
2. DB-I2: should a plain member keep the right to report a league result? This is pre-existing policy, and the plan only needs to describe it. Say so if it was meant to be captain-or-admin: that is a Cerbos change, out of this plan's "no Cerbos edit" constraint.
3. A2b-2: will the cancel sweep go through `GameLifecycleService` per game (events and hooks, id order) or a bulk UPDATE? DB-M3's lock-order note depends on the answer.

## Verdict

**Ready with changes.** Correct O-A2b1-1 and record the pre-filter decision (DB-I1). Fix the member facts and move the member guard to confirm or dispute (DB-I2). The Minor items are a cheap post-lock assertion, Task 7 construction details, and Later/Javadoc wording.
