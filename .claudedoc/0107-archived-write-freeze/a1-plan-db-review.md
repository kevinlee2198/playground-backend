# A1 plan — database review (persistence, transactions, concurrency)

Reviewer seat: `database-reviewer` (PostgreSQL 18, Hibernate 7, Spring `@Transactional`, READ COMMITTED, HikariCP `lock_timeout` 10s, Flyway V1 edited in place).
Plan: `.claudedoc/0107-archived-write-freeze/plan-A1.md`. Code: backend `main` @ `585ad90c`. Paths below are relative to `src/main/java/com/wilton/playground/` (main), `src/test/java/com/wilton/playground/` (test) or the repo root where they start with `src/`.

## What I verified independently (the D4 / D5 premises hold)

| Premise | Result | Evidence |
|---|---|---|
| All three entities are versioned | Yes. `@Version Long version`, DB `version BIGINT NOT NULL DEFAULT 0` | `league/competition/domain/League.java:92-94`, `league/casual/domain/Group.java:73-75`, `league/competition/domain/Organization.java:43-45`; V1 `:1314`, `:1363`, `:1480` |
| No `@DynamicUpdate`, no `@OptimisticLock(excluded)` on them or their bases | Yes. The only `@DynamicUpdate` uses are `core/domain/Game.java:37`, `notification/domain/CasualGroupChatRoom.java:15` and `LeagueChatRoom.java:11`. `AbstractAuditingEntity` / `AbstractTimestampEntity` carry none. So every flush is a full-row UPDATE: `status` / `archived_at` are rewritten with the loaded value. Without the version check, a stale update **would** resurrect an archived row (`status='ACTIVE'`, `archived_at=NULL`) | grep across `src/main` |
| Every write goes through the versioned entity | Yes. `LeagueRepository`, `GroupRepository` and `OrganizationRepository` have no `@Modifying` / `@Query` writes. There are no native or JDBC UPDATEs on `league`, `casual_group` or `organization`. Every `save` call site is in the three services (create ×2, update, archive) | the three repository files; `grep "leagueRepository.save\|groupRepository.save\|organizationRepository.save"` |
| Archive bumps the version | Yes. All three archives are a setter plus `save` on a managed entity: `league.setStatus(ARCHIVED)` (`LeagueServiceImpl.java:209-210`), `group.setStatus(ARCHIVED)` (`GroupServiceImpl.java:184-185`), `organization.setArchivedAt(Instant.now())` (`OrganizationServiceImpl.java:138-139`). The org soft-delete timestamp is an ordinary dirty column, so it is versioned the same way | — |
| Loads are plain, unlocked `findById` | Yes. `requireById` is `findById(...)`. Its `@Transactional(readOnly = true)` is self-invoked, so it is inert, and the caller's RW transaction applies | `LeagueServiceImpl.java:225-229`, `GroupServiceImpl.java:215-219`, `OrganizationServiceImpl.java:240-246` |
| Nothing flushes before commit in the three updates | Yes. After the setters only `repository.save(managed)` runs, which is a `merge` no-op with no SQL. So the UPDATE and its version check run at commit, outside the `try` | `LeagueServiceImpl.java:191-195`, `GroupServiceImpl.java:168-172`, `OrganizationServiceImpl.java:121-125` |
| No unarchive path, so the archived state is monotone | Yes. `setStatus(…ACTIVE)` appears only in the two creates, and `setArchivedAt` only with `Instant.now()`. No unarchive or restore mutation exists in the SDL | grep |
| No L2 cache | Yes. No `@Cache` and no `second_level` setting | grep |
| Archive side effects roll back with a losing archive | Yes. `archiveGroup`'s series cascade runs in the same transaction, and the archive events are consumed by `@ApplicationModuleListener` (after commit, async) | `GroupServiceImpl.java:187-197`; `league/listener/LeagueChatRoomSyncListener.java:99-117` |

**The D4 interleaving, traced (READ COMMITTED).**
1. U (the update) loads ACTIVE at v=n, passes read, `UPDATE` and the new freeze check, and sets the name.
2. A (the archive) loads v=n, sets ARCHIVED and commits at v=n+1.
3. U commits. Its flush runs `UPDATE … SET <all columns> , version=n+1 WHERE id=? AND version=n`. That matches 0 rows, so Hibernate raises `StaleObjectStateException`, the transaction rolls back, and Spring surfaces `ObjectOptimisticLockingFailureException`.

If A had flushed but not committed, U's UPDATE would wait on A's row lock (bounded by `lock_timeout` 10s, `src/main/resources/application.yaml:12`). After A commits, PostgreSQL re-checks the predicate against the new row version (EvalPlanQual): `version = n` is false, so 0 rows and the same outcome. If A rolls back, U proceeds. The plan's direction is correct for all three aggregates, including the org timestamp.

**What the loser gets (Q2), confirmed.** The conflict is raised by `JpaTransactionManager.doCommit`, from the `TransactionInterceptor` that wraps the service method. That is after the service's `catch (ObjectOptimisticLockingFailureException)` has exited. The controllers catch only domain exceptions (`LeagueController.java:185-200`, `GroupController.java:139-153`, `OrganizationController.java:131-144`). `GraphQLExceptionAdvice` has no handler for `OptimisticLockingFailureException` (handlers at `configuration/api/exception/GraphQLExceptionAdvice.java:30-118`). So the client gets a top-level `INTERNAL_ERROR` with `data.updateX` null. O-A1-1 is accurate. Whether to fix it now is DB-M1.

**The freeze check itself (Q4).** It reads `status` / `archivedAt` from the entity loaded in the same transaction. A stale read can only be *older*, because archive is terminal and monotone, and nothing else is cached (no L2, no DTO/projection feeding the check). A stale ACTIVE that writes fails the version check, and a stale ACTIVE that writes nothing writes nothing. No re-read after the permission check is needed: it would return the same first-level-cache instance unless you call `refresh`, and it would buy nothing. **No DB guard is warranted.** I found no write path that bypasses `@Version`. A trigger would need an exemption for the archive write itself and would force a V1 edit and a dev DB reset. Agree with D4's "checked, not locked".

**O1 query change (Q5).** The archived filters are Java-side `Optional.filter`s (`OrganizationServiceImpl.java:229, 231`). The SQL (`findById` on the PK, `findBySlug`) is byte-identical before and after, so no query plan changes. `organization.slug` is `TEXT NOT NULL UNIQUE`: a full constraint, not a partial unique index scoped to non-archived rows (V1 `:1305`). An archived org keeps reserving its slug (`existsBySlug` is unfiltered), so the slug lookup can never see two rows. `organization_active_idx (id) WHERE archived_at IS NULL` (V1 `:1317`) was never usable by either lookup, and it still serves the `findByArchivedAtIsNull` listings, which are unchanged. The parity claim holds too: `casual_group.slug` is `NOT NULL UNIQUE` (V1 `:1463`), and `league_slug_in_org_uidx (organization_id, slug)` is a full unique index (V1 `:1365`).

**Test infrastructure (Q6).** `AbstractIntegrationTest` uses per-JVM Testcontainers Postgres and Cerbos (`integration/AbstractIntegrationTest.java:63-79`). It truncates after each test and drains event publications first (`:123-144`). Nothing touches the shared dev DB. The fixtures the plan cites exist (`LeagueTestFixtures.createOrganization/createLeague/addMember/addOrgAdmin`, `GroupTestFixtures.createGroup/addGroupMember`). The Hikari pool is the default size (10), so a REQUIRES_NEW inner transaction gets its own connection.

---

## Critical

None. I found no path by which an in-flight update can write after an archive commits, or revert one.

## Important

### DB-I1 — Task 2 pins the entity mapping, not the code paths A1 relies on. A deterministic service-level race needs no hook.

- **Plan:** Task 2 Interfaces, line 291 ("a service-level interleaving cannot be forced without a hook"), and the snippet at lines 296-306 (repository `findById` / `setStatus` / `save` on both sides).
- **Evidence:**
  - All six service methods are `@Transactional` with REQUIRED propagation (`LeagueServiceImpl.java:165-213`, `GroupServiceImpl.java:147-199`, `OrganizationServiceImpl.java:103-143`). Called inside an outer `TransactionTemplate`, they join it, and nothing flushes before the outer commit (see the table above).
  - Integration tests already drive these services directly with a constructed principal (`integration/SameRequestRoleMemoIntegrationTest.java:115-131`, `principal(id, username)`).
- **Why it matters:** the repository-level test proves only that Hibernate honours `@Version`. It stays green under the regressions D4 actually depends on:
  - (a) `archiveX` is reimplemented as a `@Modifying` JPQL `update League l set l.status = …`. Without the `versioned` keyword that does not bump `version`, and the stale update then resurrects the row.
  - (b) `updateX` gains a `refresh` or re-load after the freeze check.
  - (c) The freeze check moves after a flush.

  It also never runs the new Task 1 check inside the window it is supposed to be safe in. The plan's stated purpose is "so a future `@DynamicUpdate` or a dropped `@Version` breaks a test" (line 81). Driving the real methods covers that and the cases above.
- **`GameRowLockGate` does not fit.** It holds a pessimistic lock and waits until `pg_blocking_pids` shows N waiters (`integration/GameRowLockGate.java:117-123, 137-155`). In an optimistic race nothing blocks, so `awaitWaiters(1)` would time out. A same-thread REQUIRES_NEW is deterministic by construction: no latches, no sleeps.
- **Change:** replace the Task 2 snippet with this construction, one test per aggregate. It is a *primed persistence context*. The outer transaction loads the row first, which is the moment a real update reads ACTIVE. The archive then commits in REQUIRES_NEW, which gets its own EntityManager and connection. Then the **real** `updateX` runs in the outer transaction. Its `findById` returns the primed, now-stale managed instance: ACTIVE at v0, exactly what an update that loaded before the archive holds. So the new freeze check runs inside the window and passes, and the versioned write is refused.
  - When the archive commits, the outer transaction has no pending writes, so nothing can block and there is no self-deadlock.
  - The construction is agnostic to DB-M1. With today's `save`, the outer commit throws. With `saveAndFlush`, the service call throws `StaleWriteException`.
  - Use a request-fresh principal per call, so the role memo in `principal.attributes()` is not shared.
  ```java
  TransactionTemplate updateTx = new TransactionTemplate(transactionManager);
  TransactionTemplate archiveTx = new TransactionTemplate(transactionManager);
  archiveTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  long v0 = jdbc.queryForObject("select version from league where id = ?", Long.class, leagueId);

  assertThatThrownBy(() -> updateTx.executeWithoutResult(s -> {
      League primed = leagueRepository.findById(leagueId).orElseThrow();         // the update's read: ACTIVE @v0
      archiveTx.executeWithoutResult(i ->                                         // own EM + connection
              leagueService.archiveLeague(leagueId, principal(adminId, sub)));    // commits ARCHIVED @v0+1
      League u = leagueService.updateLeague(                                      // joins updateTx; findById → primed
              new UpdateLeagueRequest(leagueId, "Late rename", null, null, null, null), principal(adminId, sub));
      assertThat(u).isSameAs(primed);                                             // proves the stale instance was used
      assertThat(u.getStatus()).isEqualTo(LeagueStatus.ACTIVE);                   // freeze check saw ACTIVE (the window)
  })).isInstanceOf(OptimisticLockingFailureException.class);   // raised by updateTx's commit-time flush (today)

  // jdbc: status = 'ARCHIVED', name = original, version = v0 + 1
  ```
  - Group: `UpdateGroupRequest(groupId, "Late rename", null, null, null)` and `groupService.archiveGroup`; assert on `casual_group`.
  - Organization: `UpdateOrganizationRequest(orgId, "Late rename", null, null)` and `organizationService.archiveOrganization`; assert `archived_at IS NOT NULL`, the name unchanged, and `version = v0 + 1`.
  - Keep the stop gate as written.
  - Update the Interfaces line to consume `LeagueService` / `GroupService` / `OrganizationService` as well as the three repositories, which are still needed for the priming `findById`.
  - Delete the "cannot be forced without a hook" sentence.

### DB-I2 — D4's "an update that commits first is simply ordered before the archive" is wrong for an archive already in flight, and that residual is unlisted and unpinned.

- **Plan:** D4 line 78 (last sentence), the residuals at line 80, and Task 4 Step 7 (line 376, accepted residuals).
- **Evidence:** the archives load unlocked (`LeagueServiceImpl.java:201`, `GroupServiceImpl.java:178`, `OrganizationServiceImpl.java:131`) and full-row-flush at commit. `ArchiveLeagueResult`, `ArchiveGroupResult` and `ArchiveOrganizationResult` have no `StaleWriteError` (`src/main/resources/graphql/league/league.graphqls:326-329`, `group/group.graphqls:314-317`, `league/organization.graphqls:205-208`). The archive controllers catch only NotFound and AccessDenied (`LeagueController.java:204-213`, `GroupController.java:158-…`, `OrganizationController.java:148-158`).
- **Scenario:**
  1. A loads ACTIVE at v=n.
  2. U loads v=n, renames, and commits v=n+1.
  3. A commits: `UPDATE … WHERE version = n` matches 0 rows, and the archive fails with a top-level `INTERNAL_ERROR`.

  `archiveGroup`'s series cascade and the module event roll back with it. This is data-safe: the version also stops the archive from reverting the rename. But the admin who clicked Archive sees a generic error, not a typed answer, and the entity stays ACTIVE. Only an update that commits *before the archive loads* is ordered before it. D4 is the plan's correctness argument and the PR copies its residuals, so the text must be right.
- **Change:**
  - Rewrite the D4 sentence: "An update that commits before the archive loads is ordered before it. One that commits while an archive is in flight makes the archive fail at commit (top-level error; nothing written, cascade and event rolled back); the admin retries."
  - Add that to the residuals at line 80 and to the Step 7 accepted residuals.
  - Add the mirror test per aggregate to Task 2, using DB-I1's primed construction with the roles swapped:
    1. The outer transaction primes with `findById`.
    2. The inner REQUIRES_NEW runs the real `updateX` (rename), which commits v0+1.
    3. The outer runs the real `archiveX`, which sees the stale ACTIVE and archives.
    4. The outer commit is expected to throw `OptimisticLockingFailureException`.
    5. Then assert `status = 'ACTIVE'` / `archived_at IS NULL`, the new name, and `version = v0 + 1`. For the group, create one ACTIVE series in the fixture and assert it is still `ACTIVE`, which pins that the cascade rolled back with the losing archive.
  - Priming matters here too: when the inner update runs, the outer has no pending writes, so it cannot wait on its own thread's row lock. If someone "simplifies" the test to run `archiveX` *before* the inner update, the outer may flush first. Today it does not, because `findByGroupIdAndStatus` only auto-flushes `game_series`. If it ever did, the inner UPDATE would block on the outer's lock and fail after 10s with `PessimisticLockingFailureException`. That signature means the test was built wrong, not that D4 is wrong.

## Minor

### DB-M1 — The `saveAndFlush` fix for O-A1-1 is cheap and safe; I recommend it in this PR for the three A1 updates (scope call, not blocking).

- **Plan:** O-A1-1 (lines 184-187), Later (line 430), and Task 2's commit-time assertion (line 302).
- **Evidence:** the existing `try { return repo.save(x); } catch (ObjectOptimisticLockingFailureException e) { throw new StaleWriteException(...) }` is dead code today, because `save` on a managed entity is a no-op merge (`LeagueServiceImpl.java:191-195` and its two siblings). `StaleWriteError` is already in all three unions, and the controllers already map `StaleWriteException`.
- **Safety:**
  - `saveAndFlush` issues the versioned UPDATE inside the `try`. A 0-row result is translated by the repository proxy to `ObjectOptimisticLockingFailureException`, which the existing `catch` catches.
  - Rethrowing `StaleWriteException` (a `RuntimeException`) rolls the transaction back, so there is no `UnexpectedRollbackException` and no half-state. Spring also clears a pre-bound EntityManager on rollback.
  - Nothing runs after the save, so the row lock is held only for the commit round-trip.
  - No new lock, no isolation change and no schema change, so it stays inside the plan's Global Constraints.
- **Cost:** three one-word main edits, plus the `save` → `saveAndFlush` stubs and verifies in the three `*ServiceImplTest` classes.
- **Benefit:** the race loser gets `StaleWriteError`, refetches, retries and gets `<X>ArchivedError`. That is the coherent story the new mutation docs imply. Update-vs-update races also get their declared answer.
- **Residual:** an empty or no-op patch still issues no UPDATE and so cannot detect the race. That is harmless, as D4 says.
- **If taken:** DB-I1's primed test needs no other change. The `updateX` call inside `updateTx` now throws `StaleWriteException`, so assert that on the call instead of on the outer commit; the JDBC assertions are unchanged. Add one unit test per service: `saveAndFlush` throwing `ObjectOptimisticLockingFailureException` yields `StaleWriteException`. Then O-A1-1 is closed for these three mutations, and the PR residual narrows to "archive losers get a top-level error" (DB-I2).
- **If not taken:** keep O-A1-1 as written, and leave Season, LeagueTeam and GameSeries for Later either way.

### DB-M2 — Tighten the Task 2 assertions.

- **Plan:** lines 302-303.
- **Change:**
  - Assert `OptimisticLockingFailureException` (the Spring parent). Depending on how the commit-time cause is wrapped (`RollbackException` → `OptimisticLockException` / `StaleObjectStateException`), Spring yields `ObjectOptimisticLockingFailureException` or its subclass `JpaOptimisticLockingFailureException`. The parent is robust to both, and the DB state is the real assertion anyway.
  - Add `version = v0 + 1` to the JDBC check. That pins "archive bumps the version exactly once" directly.
  - Keep the `isSameAs(primed)` check from DB-I1, and the matching check in each mirror test. It proves the service ran on the stale instance. A propagation slip is the other failure mode: REQUIRED or NESTED instead of REQUIRES_NEW would make the "concurrent" write reuse the outer EntityManager. Status and name would then go out in one UPDATE, and the test would fail without naming the cause. If the archive's returned entity is reachable, add `assertThat(archived).isNotSameAs(primed)` as well.

### DB-M3 — Add a version-bypass grep to the Task 4 scope checks.

- **Plan:** Task 4 Step 4 (lines 362-368).
- **Why:** D4's guarantee rests on "every write to these three tables goes through the versioned entity" (verified above). The existing greps catch new locks and `@DynamicUpdate`, but not a bulk write.
- **Change:** add `git diff main -- src/main | grep -nE "^\+.*(@Modifying|createNativeQuery|createQuery\(\"update|jdbcTemplate\.update|@OptimisticLock)"`. Expected: no hits.

### DB-M4 — After D5, the `League.organization` batch is a needless N+1. `findAllByIds` is now equivalent.

- **Plan:** D5 (lines 90-91) and the Task 3 Files list.
- **Evidence:** `LeagueController.java:335-356` loops over the distinct org ids and calls `organizationService.resolveByIdOrSlug(orgId.toString())` for each. Each call is a separate read-only transaction, a separate connection checkout and a separate `findById`. The only semantic difference from `findAllByIds` (`OrganizationServiceImpl.java:234-238`, one `WHERE id IN (…)`, archived included) was the archived filter, which D5 removes. The numeric-id-to-slug fallback is irrelevant here, because `league.organization_id` is an FK with `ON DELETE RESTRICT` (V1 `:1340`), so the id always resolves.
- **Change:** list it under Later (behaviour-neutral, a perf-only follow-up), or take it in Task 3 as one loop rewrite with no test change beyond the existing `League.organization` tests. My preference is Later, to keep Task 3 a pure semantics change.

### DB-M5 — Pre-existing redundant slug indexes (flag only; no A1 action).

- **Evidence:** `organization_slug_idx ON organization(slug)` (V1 `:1316`) duplicates the index behind `slug … UNIQUE` (`:1305`). `casual_group_slug_idx` (`:1482`) duplicates `:1463` the same way. Each costs write amplification and planner noise, and adds no capability.
- **Change:** add one line to the PR's "flagged, not fixed" list: drop both at the next V1 edit. A1 itself stays "no DB change".

### DB-M6 — State the monotonicity invariant that D4 rests on.

- **Plan:** D4 (lines 75-82).
- **Why:** "checked, not locked" is sound because (1) every write is versioned and (2) archive is terminal. A stale read can then only produce a refusal that is correct anyway, or a write the version check rejects. Point (2) is unstated. An `unarchive` or `restore` mutation added later would let a stale ARCHIVED read refuse a now-active entity (benign), and would let an unversioned restore path re-open the window.
- **Change:** add one bullet to D4: "Relies on archive being terminal (no unarchive path; `setStatus(ACTIVE)` only in create, `setArchivedAt` only `Instant.now()`). An unarchive feature must revisit D4."

---

## Verdict

**Approve with changes.** The core claim is correct for all three aggregates: no lock, no DB guard and no schema change are needed, and an in-flight update can never revert an archive. Before implementation:
- Rework Task 2 to drive the real service methods (DB-I1).
- Correct D4's reverse-direction claim, list that residual, and pin it with a mirror test (DB-I2).

The Minor items are optional. DB-M1 is the one worth deciding explicitly.
