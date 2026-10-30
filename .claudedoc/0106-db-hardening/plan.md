# 0106 DB hardening — B4/B6a follow-ups Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Close the post-merge DB review follow-ups for B4 (#157) and B6a (#159). That means:
- the missing `game.season_id` and FK indexes;
- the audit snapshot CHECK;
- the score-edit path that skips the game-row lock;
- a pinned lock strength plus a global `lock_timeout`;
- the `read_only_at` CHECK and the `@DynamicUpdate` guard.

**Architecture:** Schema changes edit `V1__initial_schema.sql` in place. The score-edit path (`GameParticipantServiceImpl.updateTeamInstance(s)`) joins the existing lock protocol. It resolves the game id(s) without loading `Game`, then locks through `GameRepository` (several games in ascending id order) before any game state is read or any Cerbos call is made. Lock waits get a 10 s bound through Hikari `connection-init-sql`. The B6a invariants are pinned twice: a DB CHECK and a metamodel guard test.

**Tech Stack:** Java 25, Spring Boot 4.1.1, Hibernate ORM 7.4.5.Final (Boot's pin), Spring Data JPA, HikariCP, PostgreSQL 18 + PostGIS (Testcontainers `postgis/postgis:18-3.6`), Flyway (V1 in place), JUnit 5 + Mockito + AssertJ + Awaitility, Gradle.

**Spec:** `.claudedoc/0106-db-hardening/db-review-b4-b6a.md` (the findings). Lock-protocol intent comes from `.claudedoc/0104-api-client-alignment/design.md` §N1 "Locking", in particular the "Known residual race" bullet: Task 2 closes that race for team scores. Executors also read `.claudedoc/0104-api-client-alignment/plan-backend-B4-B6.md` B4.10a (score-edit audit) and B4.12 (`GameRowLockGate`, `GameLockConcurrencyIntegrationTest`). Line numbers were checked at backend `main` 4284db81 on 2026-10-29.

## Verified facts the plan relies on

- **Hibernate already emits `FOR NO KEY UPDATE`.**
  - `@Lock(PESSIMISTIC_WRITE)` already renders `for no key update` on PostgreSQL. In `org.hibernate.dialect.PostgreSQLDialect` (7.4.5 sources), `getForUpdateString()` returns `" for no key update"`, and `getWriteLockString(Timeout)` uses it for every timeout except NOWAIT and SKIP LOCKED.
  - A `jakarta.persistence.lock.timeout = 0` hint renders `for no key update of <alias> nowait` (captured in Task 3; the full `for update nowait` applies only to `UPGRADE_NOWAIT` / `PESSIMISTIC_FORCE_INCREMENT`). It must still never be used: NOWAIT fails at once instead of waiting.
  - The project sets no `hibernate.dialect`, so the auto-detected `PostgreSQLDialect` applies.
  - B4-3's "switch to FOR NO KEY UPDATE" is therefore already true. Task 3 **pins** it with a behavioural test and fixes the Javadoc that says "FOR UPDATE".
- **A per-query timeout hint exists but is not used.** `PostgreSQLLockingSupport` applies a positive `jakarta.persistence.lock.timeout` hint as `set local lock_timeout = N` (connection strategy). That only covers annotated finders, so this plan uses a global setting instead (Task 3).
- **Testcontainers replaces the JDBC URL.** `AbstractIntegrationTest` and `AbstractDataJpaTest` use `@ServiceConnection`, and the `local` profile uses `spring-boot-docker-compose`. Both supply `JdbcConnectionDetails`, which replace `spring.datasource.url`. A JDBC-URL `options=-c lock_timeout=…` would therefore silently not apply in tests or in local runs. `spring.datasource.hikari.*` still binds to the pool built from those connection details.
- **`TeamInstance.game` is `@ManyToOne(fetch = LAZY)`** (`TeamInstance.java:38`).
  - `updateTeamInstances` loads through `findWithGameByIdIn` (`@EntityGraph("game")`), which loads `Game` state **unlocked**.
  - Once a `Game` is managed, a later locking query returns that same instance and does not refresh it.
  - So the game lock must come before any query that hydrates `Game`.

## Global Constraints

- Branch `0106-db-hardening/b4-b6a-followups`. One PR. Commit subjects follow repo style (`fix(db): …`, `fix(core): …`, `test(chat): …`). Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Schema edits go **in place** in `src/main/resources/db/migration/V1__initial_schema.sql`, with no V2 (backend `CLAUDE.md`). Match the file's style: plain `CREATE INDEX`, `snake_case` names `<table>_<col>_idx`, and `<table>_<what>_chk` for CHECKs.
- The PR description carries, verbatim: **"Dev DB must be dropped and recreated before deploying this PR (V1 edited in place; Flyway checksum validation fails otherwise)."**
- No backfill is needed. Nothing is deployed, and the V1 edit forces every dev DB to be recreated, so no pre-B6a archived rooms can exist.
- Lock order is unchanged: **game → game_result → team_instance**. Several games are locked in **ascending id** order. A transaction that writes a `game` row, or that decides anything from `game_status`, takes the game lock **before** any query that loads `Game` state and before any Cerbos call.
- `@Autowired` on every bean constructor. No `import *`, no inline FQCNs. Use `@Query` only when a derived query cannot express it. Edit files only with Edit/Write tools (no `sed -i` or heredocs). SLF4J logger per class (backend `CLAUDE.md`).
- Unit tests use `MockitoAnnotations.openMocks(this)` with manual constructor injection, `@Nested`, and AssertJ. Lock and concurrency tests run against **real Postgres** through `AbstractIntegrationTest` or `AbstractDataJpaTest` (Testcontainers), never H2 or mocks.
- Do **not** edit `src/test/java/com/wilton/playground/integration/GameRowLockGate.java`. U1 (#162, branch `0105-upload-hardening/u1-upload-authz`) rewrites its internals. It keeps the 4-arg constructor `new GameRowLockGate(PlatformTransactionManager, GameRepository, JdbcTemplate, Long gameId)` and `hold()` / `awaitWaiters(int)` / `release()` / `close()`, and this plan uses only those. U1 touches none of the other files in this plan (checked against U1 at 3b4b7da9). If U1 merges first, rebase; no conflict is expected.
- Gradle test runs use Docker (Testcontainers). Never run two suites at once across worktrees: the lock-gate tests are timing-sensitive (5 s gate windows).

## Process notes

- **Implementer:** load the backend skills `jpa-patterns`, `postgres-patterns`, `springboot-test-driven-development` and `springboot-patterns` before starting. Load `springboot-verification` for the ready gate.
- **Every task's review includes a `database-reviewer` pass** (`.claude/agents/database-reviewer.md`) over that task's diff, in addition to the spec/code review.
  - For Tasks 1 and 4, it checks DDL, index choice and CHECK semantics.
  - For Tasks 2 and 3, it checks lock order, lock strength and timeout behaviour.
- The final whole-branch review also includes a `database-reviewer` pass.

## Review Focus

1. **A manager's score edit racing a confirm** on the same league game.
   - Edit queued after confirm: it must see FINALIZED and write exactly one `SCORE_EDIT` audit row.
   - Edit that ties the score queued before confirm: the confirm must see the tie and return `ScoreNotEnteredError`, leaving the game unconfirmed.
   - Tests: Task 2 `confirmThenScoreEdit_editSeesFinalized_audited`, `scoreEditToTieThenConfirm_confirmRejectsTie`.
2. **Two `updateGameParticipants` batches over the same two games, listed in opposite order.** No deadlock (`40P01`); both succeed. Test: Task 2 `batchScoreEdits_oppositeGameOrder_noDeadlock`.
3. **Child-row inserts while a lifecycle transition holds the game lock.** These are the FK `FOR KEY SHARE` from team_instance, audit and `game_reminder_sent` inserts. They must not wait, while a second writer's lock on the game still must. Tests: Task 3 `gameLock_allowsConcurrentChildRowInserts`, `gameLock_stillExcludesOtherWriters`.
4. **A stuck game-lock holder.**
   - Waiters must fail in bounded time with `PessimisticLockingFailureException` instead of queueing forever.
   - The bound must actually be present on pooled connections under Testcontainers.
   - Tests: Task 3 `pooledConnections_haveTenSecondLockTimeout`, `gameLockWaiter_failsWithPessimisticLockingFailure`.
5. **A new archivable `ChatRoom` subclass that forgets `@DynamicUpdate`, or a DM/plain-group room given `read_only_at`.** The guard test fails in the first case and the DB rejects the row in the second. Tests: Task 4 `everyChatRoomTypeThatCanBeReadOnly_hasDynamicUpdate`, `readOnlyAt_onRoomTypeThatCannotBeArchived_violatesCheck`.

---

### Task 1: B4 schema hardening (season index, FK indexes, snapshot CHECK, drop redundant index)

Findings: B4-1, B4-4 (including the optional `reported_by_id` / `confirmed_by_id`, per database-reviewer "index foreign keys — always"), B4-5 (CHECK only), B4-7.

**Files:**
- Modify: `src/main/resources/db/migration/V1__initial_schema.sql`
  - `game_result` block `:1644-1656`
  - `game_result_audit` block `:1662-1678`
  - `game` alterations after `:1710`
- Test (create): `src/test/java/com/wilton/playground/league/competition/repository/LeagueGameIndexCoverageTest.java` (`extends AbstractDataJpaTest`)
- Test (modify): `src/test/java/com/wilton/playground/league/competition/repository/GameResultAuditRepositoryTest.java`

**Interfaces:**
- Produces (DDL, exact):
  - Replace `CREATE INDEX game_result_confirmed_idx ON game_result(id) WHERE confirmed_at IS NOT NULL;` (`:1656`) with:
    ```sql
    CREATE INDEX game_result_reported_by_idx    ON game_result (reported_by_id);
    CREATE INDEX game_result_confirmed_by_idx   ON game_result (confirmed_by_id) WHERE confirmed_by_id IS NOT NULL;
    CREATE INDEX game_result_forfeit_winner_idx ON game_result (forfeit_winner_team_instance_id)
        WHERE forfeit_winner_team_instance_id IS NOT NULL;
    ```
    - Why drop `game_result_confirmed_idx`: it indexes the PK under a predicate and has no reader. Standings join `gr.id = g.id` through the PK. It is pure write amplification on confirm and void.
  - In `CREATE TABLE game_result_audit`, after `game_result_audit_reason_chk`: `CONSTRAINT game_result_audit_snapshot_chk CHECK (jsonb_typeof(snapshot) = 'object')`.
  - After `game_result_audit_winner_idx` (`:1678`): `CREATE INDEX game_result_audit_actor_idx ON game_result_audit (actor_id);`
  - After `game_league_season_idx` (`:1710`): `CREATE INDEX game_season_idx ON game(season_id) WHERE season_id IS NOT NULL;`
    - It serves `GameResultRepository.findStandingsRawRows` (`where g.season_id = :seasonId`) and the `ON DELETE SET NULL` FK action. Both predicates are a strict `=`, which implies `IS NOT NULL`, so the partial index qualifies.

- [ ] **Step 1: Write the failing tests**

```java
// LeagueGameIndexCoverageTest (@Autowired JdbcTemplate jdbc)
@ParameterizedTest
@CsvSource({
    "game, season_id",
    "game_result_audit, actor_id",
    "game_result, forfeit_winner_team_instance_id",
    "game_result, reported_by_id",
    "game_result, confirmed_by_id"})
void foreignKeyColumn_isLeadingColumnOfAnIndex(String table, String column) {
    Boolean indexed = jdbc.queryForObject("""
            select exists (
              select 1 from pg_index i
              join pg_attribute a on a.attrelid = i.indrelid and a.attnum = i.indkey[0]
              where i.indrelid = ?::regclass and a.attname = ?)
            """, Boolean.class, table, column);
    assertThat(indexed).as("%s.%s needs an index led by it", table, column).isTrue();
}

// GameResultAuditRepositoryTest (reuse setUp's gameId / ACTOR_ID)
@Test
void insert_nonObjectSnapshot_violatesCheck() {
    assertThatThrownBy(() -> jdbc.update(
                    "INSERT INTO game_result_audit (game_id, action, actor_id, snapshot) VALUES (?, 'DISPUTE', ?, '[]'::jsonb)",
                    gameId, ACTOR_ID))
            .isInstanceOf(DataIntegrityViolationException.class)
            .hasStackTraceContaining("game_result_audit_snapshot_chk");
}
```

- [ ] **Step 2: Run the tests and confirm they fail.**
  - Run: `./gradlew test --tests "com.wilton.playground.league.competition.repository.LeagueGameIndexCoverageTest" --tests "com.wilton.playground.league.competition.repository.GameResultAuditRepositoryTest"`
  - Expected: FAIL. `game.season_id` fails because it is only the second column of `game_league_season_idx`. The audit actor, forfeit winner, reported_by and confirmed_by checks fail. `insert_nonObjectSnapshot_violatesCheck` fails because no exception is thrown.
- [ ] **Step 3: Apply the DDL above to V1.** Then check `grep -rn "game_result_confirmed_idx" src` returns no hits.
- [ ] **Step 4: Run the tests and confirm they pass.**
  - Run: the same command plus `--tests "com.wilton.playground.league.competition.repository.GameResultRepositoryTest" --tests "com.wilton.playground.common.repository.DataJpaInfrastructureSmokeTest"`.
  - Expected: PASS (V1 replays cleanly).
- [ ] **Step 5: Commit.** `git commit -m "fix(db): index game.season_id and game_result FKs, CHECK audit snapshot is an object, drop redundant confirmed index"`

### Task 2: Score edits take the game-row lock first (single and batch)

Finding: B4-2. It also closes design N1's "Known residual race" for team scores.

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/repository/TeamInstanceRepository.java` (two id-projection queries)
- Modify: `src/main/java/com/wilton/playground/core/repository/GameRepository.java` (multi-game lock finder, added next to `findWithLockById` `:30-31`)
- Modify: `src/main/java/com/wilton/playground/core/service/impl/GameParticipantServiceImpl.java`
  - `updateTeamInstance` `:367-408`
  - `updateTeamInstances` `:410-473`
- Modify (Javadoc only):
  - `src/main/java/com/wilton/playground/core/service/GameScoreEditHook.java`. State "Called with the game row lock held (taken before any team metadata write)".
  - `src/main/java/com/wilton/playground/league/competition/service/impl/GameResultScoreEditAuditHook.java` `:23-26`. Replace the "must not assume this path is lock-free" paragraph: the edit now locks the game row before writing team metadata, so its audit INSERT's FK `FOR KEY SHARE` is on a row this transaction already holds. Lock order game → team metadata is uniform with the lifecycle paths.
- Test: `src/test/java/com/wilton/playground/core/service/impl/GameParticipantServiceImplTest.java`. Nested `UpdateTeamInstanceScoreEditHook` (`:671-778`) and `UpdateTeamInstances` (`:780-832`): add tests and update `stubSingleUpdate` plus the batch stubs.
- Test: `src/test/java/com/wilton/playground/integration/GameLockConcurrencyIntegrationTest.java` (add three tests; reuse `race(...)`, `typename(...)`, `confirm()`, `auditActions()`, `confirmedAt()`, `gameStatus()`)

**Interfaces:**
- Produces:
  - `@Query("select ti.game.id from TeamInstance ti where ti.id = :id") Optional<Long> TeamInstanceRepository.findGameIdById(@Param("id") Long id)`. It reads the FK column and loads no `Game`.
  - `@Query("select distinct ti.game.id from TeamInstance ti where ti.id in :ids") Set<Long> TeamInstanceRepository.findGameIdsByIdIn(@Param("ids") Collection<Long> ids)`
  - `@Lock(LockModeType.PESSIMISTIC_WRITE) List<Game> GameRepository.findWithLockByIdInOrderByIdAsc(Collection<Long> ids)`. Javadoc: "Locks several games in ascending id order (Postgres takes row locks in ORDER BY order), so transactions locking overlapping sets cannot deadlock. Pass a non-empty collection."
- Order in `updateTeamInstance`:
  1. `findGameIdById(request.getId())`. If empty, throw `ResourceNotFoundException(TEAM_INSTANCE_RESOURCE_NAME, "id", id)`, the same exception as today, mapped to `ParticipantNotFoundError`.
  2. `Game game = gameRepository.findWithLockById(gameId)`. If empty, throw `ResourceNotFoundException("game", "id", gameId)`.
  3. `getTeamInstanceStrict(...)`.
  4. Ownership/invitees, then the Cerbos check.
  5. Existing body unchanged. `isFinalizedLeagueGame(game)` now reads the locked state.
- **The lock is taken unconditionally, including for roster-only edits.** This deliberately differs from the review's "only when metadata is present". The Cerbos `team_instance:update` rules read `game_status` (`cerbos/policies/team_instance.yaml:55,68,88`) for roster edits too. One rule with no branch is also simpler, and `FOR NO KEY UPDATE` keeps the cost to one indexed row lock.
- Order in `updateTeamInstances`:
  1. `Set<Long> gameIds = findGameIdsByIdIn(ids)`.
  2. If non-empty, `gameRepository.findWithLockByIdInOrderByIdAsc(gameIds)`.
  3. The existing `findWithGameByIdIn(...)`, which now returns the already-locked managed `Game`s.
  4. The rest is unchanged. Unknown ids are still skipped silently, as today.

- [ ] **Step 1: Write the failing unit tests** (`GameParticipantServiceImplTest`)

```java
@Test void updateTeamInstance_locksGameBeforeLoadingTeamInstanceOrAuthorizing() {
    // stubs: findGameIdById(10L) → Optional.of(1L); gameRepository.findWithLockById(1L) → Optional.of(game); rest as stubSingleUpdate
    service.updateTeamInstance(scoreRequest(10L, true), TestConstants.principal(ACTOR_ID));
    InOrder order = inOrder(teamInstanceRepository, gameRepository, permissionService);
    order.verify(teamInstanceRepository).findGameIdById(10L);
    order.verify(gameRepository).findWithLockById(1L);
    order.verify(teamInstanceRepository).findById(10L);
    order.verify(permissionService).hasPermission(any(), any()); // match the overload stubPermissionAllowed uses
}
@Test void updateTeamInstance_rosterOnlyEdit_alsoLocksGame() { /* metadata omitted, userIds set → verify(gameRepository).findWithLockById(1L) */ }
@Test void updateTeamInstance_unknownTeamInstance_throwsResourceNotFound_withoutLocking() {
    // findGameIdById(99L) → Optional.empty()
    assertThrows(ResourceNotFoundException.class, () -> service.updateTeamInstance(scoreRequest(99L, true), TestConstants.principal(ACTOR_ID)));
    verifyNoInteractions(gameRepository);
}
@Test void updateTeamInstances_locksDistinctGamesBeforeLoadingTeamInstances() {
    // ti 10 in game 2, ti 20 in game 1; findGameIdsByIdIn(Set.of(10L, 20L)) → Set.of(1L, 2L)
    InOrder order = inOrder(teamInstanceRepository, gameRepository);
    order.verify(teamInstanceRepository).findGameIdsByIdIn(Set.of(10L, 20L));
    order.verify(gameRepository).findWithLockByIdInOrderByIdAsc(Set.of(1L, 2L));
    order.verify(teamInstanceRepository).findWithGameByIdIn(eq(Set.of(10L, 20L)), any(), any(), any());
}
```

  Then update the existing stubs so the old tests keep passing. Mockito returns `Optional.empty()` for unstubbed `Optional` finders, which would now throw.
  - `stubSingleUpdate(game, ti)` also stubs `findGameIdById(ti.getId())` → `Optional.of(game.getId())` and `findWithLockById(game.getId())` → `Optional.of(game)`.
  - The `UpdateTeamInstances` tests and `updateTeamInstances_twoTeamsOfOneFinalizedLeagueGame_…` stub `findGameIdsByIdIn` and `findWithLockByIdInOrderByIdAsc`.

- [ ] **Step 2: Write the failing integration tests** (`GameLockConcurrencyIntegrationTest`)

  Promote `seasonId`, `redsId` and `bluesId` from `setUp` locals to fields. Add `setScore(HttpGraphQlTester, String teamInstanceId, int score)`, returning the `updateGameParticipant.__typename` through the existing `typename(...)` with input `teamInstance: { id: %s, metadata: { basketball: { score: %d } } }`. The league default sport is BASKETBALL (`LeagueTestFixtures.createLeague`).

```java
/** Edit queued behind confirm must see FINALIZED and audit; unlocked, it reads SCHEDULED, skips the audit, and never blocks (awaitWaiters(2) times out). */
@Test void confirmThenScoreEdit_editSeesFinalized_audited() throws Exception {
    fixtures.reportWithScore(owner, gameId, homeTi, 3, awayTi, 1);
    List<String> outcome = race(() -> confirm(), () -> typename(owner, "updateGameParticipant",
            "teamInstance: { id: %s, metadata: { basketball: { score: 0 } } }".formatted(homeTi)));
    assertThat(outcome).containsExactly("ConfirmGameResultResponse", "UpdateGameParticipantResponse");
    assertThat(gameStatus()).isEqualTo("FINALIZED");
    assertThat(auditActions()).containsExactly("SCORE_EDIT");
}
/** A tying edit queued before confirm commits first; confirm must see the tie (O4) and leave the game unconfirmed. */
@Test void scoreEditToTieThenConfirm_confirmRejectsTie() throws Exception {
    fixtures.reportWithScore(owner, gameId, homeTi, 3, awayTi, 1);
    List<String> outcome = race(() -> typename(owner, "updateGameParticipant",
            "teamInstance: { id: %s, metadata: { basketball: { score: 1 } } }".formatted(homeTi)), () -> confirm());
    assertThat(outcome).containsExactly("UpdateGameParticipantResponse", "ScoreNotEnteredError");
    assertThat(gameStatus()).isEqualTo("SCHEDULED");
    assertThat(confirmedAt()).isNull();
}
/**
 * Gate holds the lower-id game g1. Batch B = [g1 team, g2 team] queues first, batch A = [g2 team, g1 team] second.
 * Locking in request order lets A take g2 and then wait on g1; after release B holds g1 and waits on g2 → deadlock (40P01).
 * Locking in id order makes both wait on g1 first.
 */
@Test void batchScoreEdits_oppositeGameOrder_noDeadlock() throws Exception {
    String gameId2 = fixtures.scheduleGame(leagueId, seasonId, redsId, bluesId, "PUBLIC");
    assertThat(Long.valueOf(gameId)).isLessThan(Long.valueOf(gameId2)); // the race() gate holds gameId
    String homeTi2 = fixtures.teamInstanceId(gameId2, "Reds");
    List<String> outcome = race(
            () -> typename(owner, "updateGameParticipants", batch(homeTi, homeTi2)),
            () -> typename(owner, "updateGameParticipants", batch(homeTi2, homeTi)));
    assertThat(outcome).containsExactly("UpdateGameParticipantsResponse", "UpdateGameParticipantsResponse");
}
// batch(a, b) = "teamInstances: { teamInstances: [ { id: a, metadata: { basketball: { score: 2 } } }, { id: b, metadata: { basketball: { score: 2 } } } ] }"
```

- [ ] **Step 3: Run the tests and confirm they fail.**
  - Run: `./gradlew test --tests "com.wilton.playground.core.service.impl.GameParticipantServiceImplTest" --tests "com.wilton.playground.integration.GameLockConcurrencyIntegrationTest"`
  - Expected:
    - Compile failure first (new repository methods).
    - After stubbing the signatures, the unit tests fail on `InOrder`.
    - Each new integration test fails with an Awaitility `ConditionTimeoutException` from `gate.awaitWaiters`, because today's score edit never blocks on the game row.
- [ ] **Step 4: Implement.** Add the repository methods, apply the two orders above, and make the Javadoc edits. Read `isFinalizedLeagueGame` and `validateStatEntryModeForScoreUpdate` from the locked `game` (single) or the locked managed instances (batch).
- [ ] **Step 5: Run the tests and confirm they pass.**
  - Run: the same command plus `--tests "com.wilton.playground.integration.ScoreEditAuditIntegrationTest" --tests "com.wilton.playground.integration.GameParticipantIntegrationTest" --tests "com.wilton.playground.ModularityTests"`.
  - Expected: PASS.
  - Run `GameLockConcurrencyIntegrationTest` two more times with `--rerun`. Expected: PASS each time (no flake).
- [ ] **Step 6: Commit.** `git commit -m "fix(core): score edits lock the game row first; batch edits lock games in id order"`

### Task 3: Pin `FOR NO KEY UPDATE` and bound lock waits with `lock_timeout`

Finding: B4-3.

The lock-strength half needs no code change (see "Verified facts"). The `lock_timeout` half picks **Hikari `connection-init-sql`** over the JDBC URL `options`. Reasons:
1. `@ServiceConnection` (both test bases) and docker-compose connection details replace `spring.datasource.url`, so URL options would not reach tests or local runs. Hikari properties still bind.
2. One line in the base `application.yaml` covers every profile.
3. A per-finder `jakarta.persistence.lock.timeout` hint would bound only annotated finders. The other `@Lock` sites (`GameResultRepository`, `TeamInstanceRepository`, `GameSeriesRepository`, `OccurrenceRsvpRepository`) and FK waits would stay unbounded.

**The value is 10 s.** It is above `GameRowLockGate`'s 5 s windows, so a slow run of the lock tests cannot time out a legitimately queued writer. It is far above any real hold: a lifecycle transaction holds the row for one Cerbos round-trip plus a few statements. It is also below Hikari's 30 s `connection-timeout`, so a stuck holder surfaces as lock errors before it surfaces as pool exhaustion.

**Files:**
- Modify: `src/main/resources/application.yaml`. Add under `spring:`:
  ```yaml
  datasource:
    hikari:
      # Bounds every lock wait (row locks, FK key-share, DDL). A waiter fails with PessimisticLockingFailureException.
      # Set per pooled connection, so it also applies when @ServiceConnection / docker-compose supply the URL.
      connection-init-sql: "SET lock_timeout = '10s'"
  ```
- Modify (Javadoc only): `src/main/java/com/wilton/playground/core/repository/GameRepository.java` `:22-29` (`findWithLockById`). The current text says `SELECT ... FOR UPDATE` and "Converted so far … converted in B4", which is stale. Replace it with:
  - The lock is `FOR NO KEY UPDATE` (Hibernate's PostgreSQL `PESSIMISTIC_WRITE`). It excludes other writers of the row but not the `FOR KEY SHARE` that child-row FK checks take.
  - Every transaction that writes a `game` row, or decides on `game_status`, loads it here first. Several games go through `findWithLockByIdInOrderByIdAsc`.
  - Waits are bounded by `lock_timeout` (10 s) and fail with `PessimisticLockingFailureException` on Hibernate paths (raw `JdbcTemplate` surfaces SQLSTATE 55P03 as `UncategorizedSQLException`).
  - Never add a `jakarta.persistence.lock.timeout` of 0 (NOWAIT): it fails at once instead of waiting.
  - Lock order: game → game_result → team_instance.
- Test (create): `src/test/java/com/wilton/playground/integration/GameRowLockSemanticsIntegrationTest.java` (`extends AbstractIntegrationTest`; autowire `PlatformTransactionManager`, `GameRepository`, `JdbcTemplate`; game from `createTennisSinglesGameAndGetId(provisioned tester)`; `GameRowLockGate` 4-arg constructor)

**Interfaces:**
- Consumes: `GameRowLockGate(PlatformTransactionManager, GameRepository, JdbcTemplate, Long)`, `hold()`, `close()`.
- Produces: the runtime contract "a waiter on any lock fails after 10 s with `org.springframework.dao.PessimisticLockingFailureException` (or a subclass such as `CannotAcquireLockException`)".

- [ ] **Step 1: Write the tests.** `tx` is a fresh `TransactionTemplate(transactionManager)` on the test thread. Each test runs inside `try (GameRowLockGate gate = …) { gate.hold(); … }`.

```java
@Test void pooledConnections_haveTenSecondLockTimeout() {
    assertThat(jdbc.queryForObject("show lock_timeout", String.class)).isEqualTo("10s");
}
/** FOR NO KEY UPDATE is compatible with the FOR KEY SHARE a child INSERT's FK check takes; FOR UPDATE is not. */
@Test void gameLock_allowsConcurrentChildRowInserts() {
    // under the held gate:
    tx.executeWithoutResult(s -> {
        jdbc.execute("set local lock_timeout = '500ms'");
        jdbc.update("insert into game_reminder_sent (game_id) values (?)", gameId);
    }); // must not throw
    assertThat(jdbc.queryForObject("select count(*) from game_reminder_sent where game_id = ?", Long.class, gameId)).isOne();
}
@Test void gameLock_stillExcludesOtherWriters() {
    assertThatThrownBy(() -> tx.executeWithoutResult(s ->
            jdbc.queryForObject("select id from game where id = ? for no key update nowait", Long.class, gameId)))
        .isInstanceOf(PessimisticLockingFailureException.class);
}
/** The translation a timed-out waiter surfaces; the 10s global is pinned by pooledConnections_haveTenSecondLockTimeout. */
@Test void gameLockWaiter_failsWithPessimisticLockingFailure() {
    assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            jdbc.execute("set local lock_timeout = '200ms'");
            gameRepository.findWithLockById(gameId);
        }))
        .isInstanceOf(PessimisticLockingFailureException.class);
}
```

- [ ] **Step 2: Run the tests.**
  - Run: `./gradlew test --tests "com.wilton.playground.integration.GameRowLockSemanticsIntegrationTest"`
  - Expected: `pooledConnections_haveTenSecondLockTimeout` FAILS (`"0"`). The other three PASS, because they pin current Hibernate 7.4.5 behaviour.
  - Sanity check that the pin bites. This is an uncommitted local edit to the test only; never touch `GameRowLockGate`.
    1. In `gameLock_allowsConcurrentChildRowInserts`, replace `gate.hold()` with a background `TransactionTemplate` that runs `jdbc.queryForObject("select id from game where id = ? for update", Long.class, gameId)` and then waits on a latch.
    2. The insert must now fail with a lock timeout.
    3. Revert the edit.
- [ ] **Step 3: Implement.** Add the YAML and the Javadoc. Grep `grep -rn "RESET lock_timeout\|RESET ALL\|DISCARD ALL" src/main` and expect no hits. `RESET` would revert a session `SET` to the server default of 0.
- [ ] **Step 4: Run the tests and confirm they pass.**
  - Run: the same command plus `--tests "com.wilton.playground.integration.GameLockConcurrencyIntegrationTest" --tests "com.wilton.playground.common.repository.DataJpaInfrastructureSmokeTest"`.
  - Expected: PASS.
  - Evidence for the PR: run `SPRING_APPLICATION_JSON='{"logging":{"level":{"org.hibernate.SQL":"DEBUG"}}}' ./gradlew test --rerun --tests "com.wilton.playground.integration.GameRowLockSemanticsIntegrationTest"` once. Copy into the PR one logged `findWithLockById` statement ending in `for no key update` (with or without `of <alias>`).
- [ ] **Step 5: Commit.** `git commit -m "fix(db): bound lock waits with a 10s lock_timeout; pin the game lock as FOR NO KEY UPDATE"`

### Task 4: B6a read-only invariants (CHECK, `@DynamicUpdate` guard, `markReadOnly` contract)

Findings: B6a-1, B6a-2, and B6a-3 (Javadoc note).

**Files:**
- Modify: `src/main/resources/db/migration/V1__initial_schema.sql`. After `chat_room_owner_by_type` (`:1735-1739`), add:
  ```sql
  ALTER TABLE chat_room ADD CONSTRAINT chat_room_read_only_by_type
      CHECK (read_only_at IS NULL OR room_type IN ('LEAGUE', 'CASUAL_GROUP'));
  ```
- Modify (Javadoc only): `src/main/java/com/wilton/playground/notification/service/ChatRoomService.java` `markReadOnly` (`:82-87`). Append:
  > Runs a bulk update with `clearAutomatically`: it flushes, then **detaches every entity in the caller's persistence context**. Call it only from a transaction of its own (today the `REQUIRES_NEW` listener transaction in `LeagueChatRoomSyncListener`). Entities the caller loaded before the call are detached afterwards, so changes to them are not persisted.
- Test (create): `src/test/java/com/wilton/playground/notification/repository/ChatRoomReadOnlyInvariantsTest.java` (`extends AbstractDataJpaTest`; autowire `EntityManagerFactory`, `JdbcTemplate`)

**Interfaces:**
- Produces (test-only constant): `Set<String> NEVER_READ_ONLY_ROOM_TYPES = Set.of("DIRECT_MESSAGE", "GROUP")`, commented "the room types `chat_room_read_only_by_type` forbids". Every concrete `ChatRoom` entity whose `@DiscriminatorValue` is **not** in this set must be dynamic-update. A new subclass is therefore checked by default.

- [ ] **Step 1: Write the tests**

```java
@Test void everyChatRoomTypeThatCanBeReadOnly_hasDynamicUpdate() {
    MappingMetamodel metamodel = entityManagerFactory.unwrap(SessionFactoryImplementor.class).getMappingMetamodel();
    List<Class<?>> readOnlyCapable = entityManagerFactory.getMetamodel().getEntities().stream()
            .<Class<?>>map(EntityType::getJavaType)
            .filter(t -> ChatRoom.class.isAssignableFrom(t) && !Modifier.isAbstract(t.getModifiers()))
            .filter(t -> !NEVER_READ_ONLY_ROOM_TYPES.contains(t.getAnnotation(DiscriminatorValue.class).value()))
            .toList();
    assertThat(readOnlyCapable).contains(LeagueChatRoom.class, CasualGroupChatRoom.class); // not vacuous
    // Runtime binding, not annotation presence: @DynamicUpdate is not inherited from the root.
    assertThat(readOnlyCapable).allSatisfy(t ->
            assertThat(metamodel.getEntityDescriptor(t).isDynamicUpdate()).as(t.getSimpleName()).isTrue());
}

@ParameterizedTest
@ValueSource(strings = {"DIRECT_MESSAGE", "GROUP"})
void readOnlyAt_onRoomTypeThatCannotBeArchived_violatesCheck(String roomType) {
    assertThatThrownBy(() -> jdbc.update(
                    "INSERT INTO chat_room (name, room_type, read_only_at) VALUES ('room', ?, now())", roomType))
            .isInstanceOf(DataIntegrityViolationException.class)
            .hasStackTraceContaining("chat_room_read_only_by_type");
}
```

- [ ] **Step 2: Run the tests.**
  - Run: `./gradlew test --tests "com.wilton.playground.notification.repository.ChatRoomReadOnlyInvariantsTest"`
  - Expected: the CHECK cases FAIL (no exception). The guard PASSES (both subclasses are annotated today).
  - Sanity check: temporarily remove `@DynamicUpdate` from `LeagueChatRoom`, re-run, and expect the guard to FAIL naming `LeagueChatRoom`. Restore it.
- [ ] **Step 3: Implement.** Add the V1 CHECK and the Javadoc.
- [ ] **Step 4: Run the tests and confirm they pass.**
  - Run: the same command plus `--tests "com.wilton.playground.integration.ChatRoomReadOnlyPersistenceIntegrationTest" --tests "com.wilton.playground.integration.LeagueChatSyncIntegrationTest" --tests "com.wilton.playground.integration.ChatMessageIntegrationTest"`.
  - Expected: PASS. The positive paths (CASUAL_GROUP and LEAGUE rooms become read-only) still satisfy the CHECK.
- [ ] **Step 5: Commit.** `git commit -m "test(chat): CHECK read_only_at by room type and guard @DynamicUpdate on archivable rooms"`

### Task 5: Ready gate

- [ ] **Step 1: Build.** `./gradlew clean assemble -x test`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 2: Format.** `./gradlew spotlessApply && git diff --exit-code`. Expected: exit 0.
- [ ] **Step 3: Full suite.** `./gradlew test`. Expected: all pass, including `ModularityTests`, `SchemaConventionsTest` and every integration suite. Record total and passed.
  - This is also the check that the 10 s `lock_timeout` does not break `AbstractIntegrationTest.cleanup()`. Its `TRUNCATE … CASCADE` now fails after 10 s instead of waiting forever if a listener transaction is still in flight.
  - If a cleanup flake appears, the fix is `SET LOCAL lock_timeout = 0` around that TRUNCATE inside an explicit transaction. Do not raise the global value.
- [ ] **Step 4: Greps.** Expected: no hits for any of them.
  - `grep -rn "game_result_confirmed_idx" src`
  - `grep -rn "RESET lock_timeout\|RESET ALL\|DISCARD ALL" src/main`
  - `grep -rn "FOR UPDATE row lock" src/main/java` (stale Javadoc)
  - The Phase 4 security greps from `springboot-verification`, as in the B5.4 gate.
- [ ] **Step 5: Phase 5 checklist**, including "Flyway migrations are correct (V1 file)".
  - New indexes and CHECKs sit next to their tables.
  - A fresh `./gradlew test` replays V1.
  - **Run a final `database-reviewer` pass on the whole branch diff.**
- [ ] **Step 6: PR description.** Include:
  - VERIFICATION REPORT.
  - The **dev-DB reset note** (Global Constraints wording).
  - "No backfill: nothing deployed; recreated DBs have no pre-B6a archived rooms."
  - The `lock_timeout = 10s` behaviour change. Lock waits now fail as `PessimisticLockingFailureException`, which surfaces as a GraphQL INTERNAL_ERROR, instead of hanging.
  - The Hibernate-emits-`FOR NO KEY UPDATE` finding (with the logged statement from Task 3 if captured).
  - The U1 overlap statement (none).
  - Open issues below, for the reviewer.

---

## Open issues (findings not planned, or resolved differently)

**Resolved without code changes, or by a different decision**
- **B4-3 "switch to FOR NO KEY UPDATE": already true.** Hibernate 7.4.5 `PostgreSQLDialect.getForUpdateString()` returns `for no key update`. Task 3 pins it and fixes the stale Javadoc. No native query or dialect override is needed.
- **B4-2 "lock only when metadata is present": rejected.** The lock is taken unconditionally (Task 2 Interfaces). Roster-only edits also pass a Cerbos check that reads `game_status`, and one rule is simpler.
- **B4-1 optional `(season_id, game_status)`: rejected.** The FORFEITED filter is an OR against the result join, and the FK action needs only `season_id`. The single-column partial index serves both.
- **B4-4 optional `reported_by_id` / `confirmed_by_id` indexes: planned** (Task 1), per the database-reviewer rule "index foreign keys — always". `game_result` holds one row per league game, so the write cost is negligible.

**Rejected**
- **B4-5 append-only trigger (`BEFORE UPDATE … raise_exception`).** `game_result_audit.winner_team_instance_id` is `ON DELETE SET NULL`, and that FK action is an UPDATE on audit rows. A trigger would make deleting a voided game fail, the exact case B4 review #6 fixed. The repository-only `save` API stays the guard.
- **B6a-3 cheaper `existsById`-style type check, and a truthful debug log for the ignored `markReadOnly` row count.** This is a rare listener path, and the log is debug-level and cosmetic.

**Deferred**
- **B4-5 audit history lost on game hard delete (`ON DELETE CASCADE`).** Accepted, as documented in the entity Javadoc. Revisit only if the audit becomes a compliance record (then use SET NULL with nullable `game_id`, or soft-delete games).
- **B4-6 `(game_id, action, created_date)` index.** No reader exists. Add it with the first per-action query.
- **B4-8 standings built from several READ COMMITTED snapshots.** Standings are display-only and self-heal on the next read, and this is outside the input scope. The candidate fix is `@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)` on `StandingsServiceImpl`.
- **Other writers still read `game_status` unlocked.** These are `updateIndividualParticipant(s)`, per-player stat writes in `statistic`, and `createTeamInstance(s)` / guest adds. Design N1 accepts this "known residual race" against `finalizeGameResults`. League games are team games, so Task 2 closes the confirm and tie races that matter. Casual games have no confirm step.
- **Lock timeout surfaces as GraphQL INTERNAL_ERROR, not a typed retryable error.** It occurs only behind a stuck holder, and no client retry contract exists yet.
- **`statement_timeout` / `idle_in_transaction_session_timeout`.** These are not in the findings. `lock_timeout` bounds the waiters, which is what the finding asks for.
- **Side effects of `lock_timeout` on other lock users.** Quartz shares the Hikari pool; its JDBC store (`JobStoreCMT`) takes short `QRTZ_LOCKS` row locks even when non-clustered, held for milliseconds, so 10 s is far above their hold time. Flyway uses the pool only in prod (tests and local runs give it its own unpooled datasource); its advisory lock is a retrying try-lock, so the effect is that a future migration blocked behind a long query fails startup after 10 s instead of hanging. Revisit before running multiple instances.
- **B6a-4 send check-then-act window, and archive → read-only being eventually consistent.** This is benign (one message) and the listener is idempotent and retried, as the review accepted.
- **B6a-5 backfill: not needed** (Global Constraints). **Unarchive:** no code path exists. Whoever adds one must clear `read_only_at` with a bulk update; the CHECK allows NULL for every type.

## Self-review notes

- **Coverage of the review's findings:**
  - Planned: B4-1 → T1; B4-2 → T2; B4-3 → T3; B4-4 → T1; B4-5 CHECK → T1; B4-7 → T1; B6a-1 → T4; B6a-2 → T4; B6a-3 note → T4.
  - Open issues: B4-5 trigger and CASCADE, B4-6, B4-8, B6a-3 alternative, B6a-4, B6a-5.
  - Design N1's "Known residual race" is closed for team scores by T2.
- **Type consistency:** `TeamInstanceRepository.findGameIdById(Long) → Optional<Long>`, `TeamInstanceRepository.findGameIdsByIdIn(Collection<Long>) → Set<Long>` and `GameRepository.findWithLockByIdInOrderByIdAsc(Collection<Long>) → List<Game>` are defined once (T2 Interfaces) and reused by name in T2 tests and the T3 Javadoc. `GameRowLockGate` is used only through U1-stable members.
- **Proportion:** code appears only for the DDL, the YAML line and the tests that pin lock semantics. Service changes are given as call orders.
