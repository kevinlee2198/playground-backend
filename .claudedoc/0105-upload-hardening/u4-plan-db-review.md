# Plan U4: database-reviewer pre-implementation review

I reviewed `.claudedoc/0105-upload-hardening/plan-U4.md` against backend `main` @ `b82af4d8` (U3 merged), acting as `database-reviewer` with `postgres-patterns` and `jpa-patterns`. Scope: D6 (confirm re-check under the row lock), D8 (delete path and lock order), D9 (read side), Task 1's V1 edit, and the concurrency tests in Tasks 3 and 5. The SDL, the unions, Cerbos and the client are out of scope.

**Verdict: APPROVE WITH CHANGES.** D8 is correct. `existsById` after the slot is the right primitive (I read the source), the lock graph has no cycle (I checked on real Postgres), and both outcomes of "Remove" racing a replace are now typed results, with no top-level error. The deadlock claim behind "PERMANENT only" is true, but it is not the whole reason. The other obvious option, deleting a pending row with no slot, does not deadlock. It silently deletes the logo that was just promoted (verified), and `main` has that bug today. I1 makes the race test deterministic, so it actually catches the `findById` regression it is meant to catch. Apply I1 and I2 before Task 3. The Minors are plan text or small test edits. No V1 index change is needed.

**Counts: Critical 0, Important 2, Minor 7.**

**Verified on a throwaway `postgres:18` (18.6) container, since removed.** The table matched `resource_metadata`'s columns, its four indexes and the partial unique index. Sessions ran in parallel, with the advisory key `hashtextextended('LEAGUE_LOGO:7', 0)`.
- **Replace wins** (confirm queued on the slot first, delete second). C locks pending A, waits on the slot, then deletes P and promotes A. D reads P (`step 1 sees 1`) and waits on the slot. After C commits, D's `select count(*) … where id = P` returns **0** and its `delete … where id = P` affects **0 rows**. End state: one PERMANENT row, A.
- **Delete wins** (delete queued first). D's count is 1, so it deletes P. C then finds no previous row and promotes A. End state: one PERMANENT row, A. No deadlock in either order.
- **The slot is granted in queue order.** In both runs, whichever session queued first got the slot first. `pg_stat_activity` shows both waiters as `Lock/advisory`.
- **Slot, then pending row, deadlocks** (D8's claim). C holds pending A `FOR NO KEY UPDATE` and waits on the slot, while D holds the slot and runs `DELETE … WHERE id = A`. The result is `ERROR: deadlock detected` (40P01) after `deadlock_timeout` (1 s, well under the 10 s `lock_timeout`), and C is the victim.
- **A pending-row delete with no slot deletes the promoted row** (I2). D's `DELETE … WHERE id = A` waits on C's row lock, then C promotes A and commits. Under READ COMMITTED, D re-checks only `id = A` on the new row version and returns `D deleted | 2 | PERMANENT`. End state: **zero** current rows. C had already deleted P, and its caller was told the confirm succeeded.
- **`EXPLAIN ANALYZE` of the logo batch.** The data was 260k rows: 50k avatars, 200k game media, and 5k `LEAGUE_LOGO` and 5k `GROUP_LOGO` PERMANENT rows, plus about 700 REQUESTED logos. The query was `purpose = ? AND owner_entity_id = ANY(50 ids) AND resource_status = ?`.
  - **Custom plan:** `Bitmap Index Scan on …single_current_uidx`, `Index Cond: purpose = 'LEAGUE_LOGO' AND owner_entity_id = ANY(...)`, 5 buffers.
  - **Generic plan:** `Bitmap Index Scan on …owner_idx` with `Filter: resource_status = $3`, which removed 8 rows (the REQUESTED ones), 7 buffers.
  - **Literal `IN (...)`:** the same as the custom plan.
- **`existsById`'s SQL shape** (`select count(id) … where id = ?`) is an `Index Only Scan using …pkey`.

**Read, not run:**
- `SimpleJpaRepository` in spring-data-jpa **4.1.1** (the resolved version). `existsById` (`:369-388`) builds `QueryUtils.getExistsQueryString`, a JPQL `select count(x) from ResourceMetadata x where x.id = :id`, and runs it through `entityManager.createQuery(...).getSingleResult()`. It never consults the persistence context. `findById` is `em.find`, which does. `delete(entity)` (`:205-230`) calls `em.remove` on a managed entity.
- `ResourceMetadata` has no `@Version`, so the flushed DELETE is `where id = ?` alone. Hibernate's 0-row check on it is inferred, as in U3 M6, and was not run.

**Not run:** no Gradle tests, and no Hibernate SQL logging.

## Findings

### Important

**I1. Task 3 and Task 5: both race tests pick the slot winner by thread scheduling, and only one winner can catch the regression D8 exists to prevent.** (D8; Task 3 `removeDuringReplace_…`, Task 5 `removeDuringLogoReplace_…`, Task 3 Step 4 "run 5 times")

- Both tests submit the two requests, call `gate.awaitWaiters(2)` and then `gate.release()`. Postgres grants the slot to whichever session queued first (verified), and the queue order is whichever HTTP thread reached `lockOwnerSlot` first.
- **Only the "replace wins" order tells `existsById` and `findById` apart.**
  - **Replace wins:** with `findById`, the delete gets its cached P back, `em.remove`s it, and its flush affects 0 rows (verified at the SQL level). That surfaces as the U3 top-level error, so the test fails, as intended.
  - **Delete wins:** both primitives return true, and the test passes either way.
- So a regression fails about half the runs on any one CI run. Five local reruns do not make CI deterministic.
- `GameRowLockGate` already supports a fixed order: `awaitWaiters` counts the waiters behind the holder.

**Plan change:** split each race into two deterministic tests and drop the "5 times" step.
- `removeDuringReplace_replaceQueuedFirst_removeIsNotFound`:
  1. `hold()`
  2. submit the confirm of A
  3. `awaitWaiters(1)`
  4. submit `deleteResource(P)`
  5. `awaitWaiters(2)`
  6. `release()`

  Assert:
  - the confirm returns `ConfirmUploadResponse` and the delete returns `ResourceNotFoundError`
  - neither has top-level errors
  - the PERMANENT rows are exactly [A]
  - `deleteObject(P.key)` ran exactly once, by the replace
- `removeDuringReplace_removeQueuedFirst_bothSucceed`: the same steps with the submissions swapped. Assert `DeleteResourceResponse` and `ConfirmUploadResponse`, PERMANENT == [A], and `deleteObject(P.key)` exactly once, by the delete.
- Do the same for the Task 5 logo pair (two admins).
- Each test still fails on `main`, which keeps RED honest. The replace-first test fails on the top-level error. The remove-first test times out in `awaitWaiters(2)`, because `main`'s delete takes no slot and so never queues.

**I2. D8 gives a true but incomplete reason for "PERMANENT only". The real hazard is a pending delete without the slot, and that hazard is live on `main`.** (D8 "PERMANENT only, because a pending row would deadlock"; D13 row 3; Task 3 Files `ResourceService` Javadoc)

- The deadlock argument holds only if a pending-row delete takes the slot (slot → pending row, against the confirm's pending row → slot). That gives 40P01, verified.
- **The obvious fallback is worse than a deadlock.** A pending-row delete that skips the slot, which is exactly what `main`'s `deleteResource` does (`findById` with no status filter, `ResourceServiceImpl.java:238-253`), does not deadlock. It goes like this:
  1. It waits on the confirm's row lock.
  2. The confirm promotes the row and commits.
  3. Postgres re-evaluates `WHERE id = ?` on the new row version and deletes the **just-promoted current file** (verified: `D deleted | 2 | PERMANENT`).
  4. The replace had already removed the previous file, so the owner ends with **no** current file, and both callers got success.
  5. Hibernate raises nothing, because the delete hit 1 row.
- U3 D6 listed this waiter, but only as "waits on the row lock". So U4's "PERMANENT only" also fixes a real bug, not just a client-visible break.
- If a later simplifier lets pending rows be deleted again "without the slot, to avoid the deadlock", the bug silently comes back.

**Plan change:**
- **D8, rewrite the bullet:** "PERMANENT only. A pending row can't be deleted safely. With the slot, the delete deadlocks against its confirm (slot → row vs row → slot, 40P01). Without the slot, it waits on the confirm's row lock and then deletes the row the confirm just promoted, because the DELETE re-checks only `id`, leaving the owner with no current file. `main` has the second bug today, and U4 fixes it."
- Put the same two sentences in the `deleteResource` Javadoc (Task 3 Files) and the `lockOwnerSlot` Javadoc (M5).
- **D13 row 3:** add "fixes a race in which a delete during confirm removed the newly confirmed file".
- **Task 6 Step 7:** use the corrected sentence as the D8 line in the PR.

### Minor

**M1. Close the plan's open question on `existsById`, and pin it against a "simplification".** (D8 "`existsById`, not `findById`")
- The plan's reasoning is correct for spring-data-jpa 4.1.1:
  - `existsById` runs a JPQL count query and never uses the persistence context.
  - `findById` is `em.find`, which returns the cached instance loaded in step 1 without SQL.
  - The class-level `@Transactional(readOnly = true)` joins the outer read-write transaction and does not switch it to read-only.
  - Under READ COMMITTED, the count statement takes a fresh snapshot after the slot wait (verified: it returns 0 once the replace commits).
- The query auto-flushes first, which is harmless because nothing is dirty yet.
- **Plan change:**
  - Move the claim into Verified facts, citing `SimpleJpaRepository.java:369-388` (4.1.1).
  - Add an implementation comment: "Must query: `findById`/`getReferenceById` return the entity cached at step 1 and miss a replace that committed while we waited."
  - Re-running `findByIdAndResourceStatus(id, PERMANENT)` would also work, since it is a JPQL query too, but `existsById` is clearer.
  - Keep `delete(row)`. Under the slot, nothing else can delete or update a PERMANENT single-purpose row:
    - replace takes the slot
    - cleanup touches REQUESTED rows only, with SKIP LOCKED
    - promote updates only the pending row

**M2. D9: the batch is one query for the rows, but `downloadUrl` is still one query and one transaction per logo.** (D9; Review Focus 5)
- `ImageResource.downloadUrl` is a `@SchemaMapping` (`ResourceController.java:156-159`). It calls `generateDownloadUrl(id)`, which runs `findByIdAndResourceStatus` in its own `readOnly` transaction (`ResourceServiceImpl.java:219-233`). A page of 50 leagues selecting `logo { ... on ImageResource { downloadUrl } }` therefore costs 1 batch query, plus 50 primary-key lookups and 50 connection checkouts.
- The lookups are cheap (an index-only scan on the primary key), but the pattern is N+1.
- It already exists for profile pictures, and no client selects `logo` yet, so it should not block U4.
- **Plan change:**
  - Make D9's claim precise: "one `getCurrentByOwners` per type per batch; `downloadUrl` stays per resource (existing)".
  - Add a Later item: a `@BatchMapping(typeName = "ImageResource", field = "downloadUrl")` backed by `findByIdInAndResourceStatus`. `ResourceGraphQLDto` has identity equality, so C3 holds. The alternative is to carry the key on the DTO from the row the batch already read.
  - Do this before the logo UI ships a list view.

**M3. D4: the archive freeze is checked, not locked, so an in-flight confirm or delete can change a just-archived logo.** (D4, D6 step 4, D8 step 3)
- The guard reads the league, group or organization with a plain `findById`. MVCC never blocks that read, so it never waits for the archive.
- Archive is an optimistic `@Version` update of the target row (`LeagueServiceImpl.java:205-213`, `GroupServiceImpl.java:185-188`, `OrganizationServiceImpl.java:142`). A confirm whose guard read the target just before archive committed then promotes after it.
- The window is the S3 verify (≈ 6 s at worst).
- Taking `FOR SHARE` on the target at confirm would close the window:
  - It creates no cycle, because archive never touches `resource_metadata` or the slot.
  - It adds a lock to the order (pending row → target row → slot).
  - It makes every confirm wait on any concurrent `updateLeague`.
  - `updateLeague` itself ignores the freeze anyway (O2).
- **Plan change:** accept the window. Add to D4: "Checked, not locked: a confirm or delete already past its guard when the archive commits still completes. The window is that request's S3 verify."

**M4. No concurrent test for logo confirms, which is the case that proves the slot is keyed by the target, not the uploader.** (D6, Task 4/5 tests)
- U3's `concurrentAvatarConfirms_…` covers the generic code, but for an avatar the owner and the uploader are the same id. D6 removes the `expectedOwnerEntityId = principal.id()` assumption, and a regression that keyed the slot or the previous-row lookup on the principal would still pass every avatar test.
- For logos, two admins have two different ids and one owner, so a principal-keyed slot would let both replaces run at once.
- Concretely: with no previous logo, both promotes commit, and the second hits `resource_metadata_single_current_uidx`, which gives a top-level `BAD_REQUEST`. With a previous logo, both try to delete it, and one fails.
- **Plan change:** add `LogoIntegrationTest.twoAdmins_confirmConcurrently_exactlyOneCurrentLogo`:
  - `forOwnerSlot(LEAGUE_LOGO, leagueId)`
  - a pending row from each admin
  - submit both confirms, then `awaitWaiters(2)`, then `release()`
  - assert both return `ConfirmUploadResponse` and exactly one PERMANENT `LEAGUE_LOGO` row exists for the league
- `awaitWaiters(2)` itself fails if the slot were keyed per uploader, because the second confirm would not queue behind a gate held on the league's slot.

**M5. `lockOwnerSlot`'s Javadoc should state the whole lock order, now that two paths take the slot.** (Global Constraints "Lock order"; D8)
- Today it says "Serializes single-purpose replaces per owner" (`ResourceMetadataRepository.java:49-52`).
- **Plan change:** add Task 3 to its Files list, and make the Javadoc read: "Taken by replace-on-confirm (after the pending row's lock) and by `deleteResource` (before the current row's). Never take a pending row's lock after this lock (D8)."
- That matches the Task 6 Step 6 checklist line and puts the rule where the next caller will read it.

**M6. `deleteForOwningModule` deletes by id with no slot.** (Scope; D8 "Nothing else locks a PERMANENT single-purpose row except a replace")
- It is called by core and notification for game and chat media only, so D8's claim holds today.
- If a future owner module passed it a single-purpose id, it would bring back the U3 0-row race, or I2's race on a pending row.
- **Plan change:** one line in its Javadoc: "Multi-file purposes only: single-purpose files are removed through `deleteResource` under the owner slot." Optionally also throw `IllegalStateException` when `purpose.single()`.
- No test is needed beyond the existing ones.

**M7. Record what the remover sees when the replace wins, for the logo UI.** (D8; PO-U4-2; Later "Logo UI")
- In the replace-first order (I1), the admin who clicked "Remove" gets `ResourceNotFoundError` ("Resource not found"), while the new logo is showing. That is consistent with "later commit wins", and it fixes U3's top-level error, but it reads as a failure.
- **Plan change:**
  - D8: "a Remove that loses to a replace returns `ResourceNotFoundError`; the logo shown is the replacement".
  - Later "Logo UI": "treat `ResourceNotFoundError` on remove as already changed, and refetch `logo`".

## Q1. The delete path: primitive, lock order, deadlock claim, race outcome

- **Primitive:** `existsById` hits the database and sees commits made while waiting (M1). `findById` would not.
- **Lock order:**

  | Path | Locks, in order |
  |---|---|
  | Confirm | pending row (`FOR NO KEY UPDATE`) → guard (plain reads, no locks) → S3 → slot → old PERMANENT rows (bulk DELETE) → the pending row's UPDATE (already held) |
  | Delete | guard (plain reads) → slot → the PERMANENT row (DELETE at flush) |

  - The delete never locks a pending row, and the confirm locks the old PERMANENT row only after the slot. So the only shared lock is the slot, and both paths take it at the same position relative to the PERMANENT rows. There is no cycle, which I verified in both orders.
  - Two concurrent Removes of the same row serialize on the slot. The second gets count 0 and `ResourceNotFoundError`.
  - The cleanup takes REQUESTED rows only, with SKIP LOCKED, and never the slot.
- **The deadlock claim:** correct (40P01 verified), but see I2 for the fuller reason.
- **Racing a replace:**
  - U3 D7's accepted residual was a top-level `INTERNAL_ERROR` when the replace won: the delete's cached `em.remove` flushed a 0-row DELETE. When the delete won, the bulk DELETE simply found nothing.
  - After U4: when the replace wins, the remover gets `ResourceNotFoundError`. When the delete wins, both callers succeed. In both orders the final state is exactly one current file, the replacement, and the replaced object's S3 delete runs exactly once.
  - Slot hold time on either path is milliseconds, because no S3 call runs under the slot. A waiter cannot approach the 10 s `lock_timeout` unless the database itself stalls.

## Q2. Column drops

- **The three columns** (`V1:1308`, `:1354`, `:1477`) have no FK, index, view, trigger or audit table. `grep -in logo V1` hits only them, the purpose check and the partial index. There are no `CREATE VIEW` or `MATERIALIZED` statements in V1.
- **Test SQL.** There is no `src/test/resources`. Every native INSERT into these tables lists its columns explicitly and omits `logo_resource_id`:
  - `InvitationIntegrationTest:1121, 1164, 1206`
  - `GameLeagueColumnsRoundTripTest:199, 207, 235`
  - `GameRepositoryTest:53, 144, 156`
  - `SeasonRepositoryTest:76`

  No `select *` maps rows onto these entities. No test references `logoResourceId`.
- **`ddl-auto: validate`** (`application.yaml:20`) fails when a *mapped* column is missing. A column with no mapping passes. Landing the entity and V1 edits together (Task 1 Step 3) is therefore the safe choice, though only the order "entity first" is strictly required. Testcontainers builds a fresh database per run.
- **Dev database.** Any local database already migrated with the old V1 fails Flyway's checksum validation, and that includes other worktrees pointed at `localhost:5432/playground`. The PR's "drop and recreate" note covers it. Say that it applies to every worktree that shares the dev database.

## Q3. Read side

- **The query.** `findByPurposeAndOwnerEntityIdInAndResourceStatus` with a logo purpose uses the partial unique index under a custom plan, or `resource_metadata_owner_idx` plus a status filter under a generic one. Both are bounded by the owner ids, at 5-7 buffers for 50 owners (verified above). The partial index already lists the three logo purposes, so no index change is needed.
  - `resource_metadata_user_idx` and the primary key are not involved.
  - The `HashMap` is safe because the partial index guarantees at most one row per owner.
  - An empty id set short-circuits (`ResourceServiceImpl.java:321-323`).
- **Batching.** `Owner.logo` shares the `League.logo` and `Group.logo` DataLoaders, so an invite-link `Owner` adds no query. Each `@BatchMapping` call is its own read-only transaction, which means three connection checkouts at most per response.
- **N+1:** only through `downloadUrl` (M2).

## Q4. Confirm for logos

- **Final owner.** Logos pass `linkOwnerEntityId = null`, so the slot key, the previous-row lookup and the index all use `pending.owner_entity_id`, the target id supplied at request. This is consistent with U3 I2.3. Purpose is part of both the slot key and the index, so a league id and a group id that share a number never collide.
- **The guard under the pending lock:**
  - It runs one primary-key `SELECT` on `league`, `casual_group` or `organization`, plus the principal-attribute reads (memoized per request) and two Cerbos calls.
  - Every read is a plain MVCC read. None takes a lock or touches `resource_metadata` or the slot, so the lock graph is unchanged.
  - The loaded target entity is managed but not dirty: `GameDefaults` variants are records with value `equals`, so the JSON column does not dirty-check true. It therefore does not flush an UPDATE or bump `@Version` on the target.
  - The cost is milliseconds on top of U3's ≈ 6 s S3 budget. The only waiters are the uploader's own double-submit, and the cleanup, which skips locked rows. I agree with O5.
- **Two admins confirming concurrently.** They hold different pending rows, verify in parallel and serialize on the league's slot. The second sees the first's committed promote (READ COMMITTED), deletes it and promotes its own. The unique index is never reached. This is U3 Q1 with a different key, and M4 adds the test that proves the key.

## Q5. Test realism

- **The races really are concurrent.** They make real HTTP requests on `RANDOM_PORT` threads against the shared PostGIS Testcontainer. The gate holds the slot on its own transaction, and `awaitWaiters` uses `pg_blocking_pids`, which reports advisory waiters.
- **They can fail:**
  - A delete with no slot never queues, so `awaitWaiters(2)` times out.
  - A slot taken in the wrong order deadlocks one request (top-level error).
  - A delete that uses `findById` fails only in the replace-first order. I1 fixes the order.
- **The "delete vs confirm" case** (`pendingProfilePicture_delete_…`) is sequential, which is enough. The service now rejects a REQUESTED row before it takes any lock, so no interleaving exists to test.
- **The unit tests** (`single_inOrder_guard_slot_recheck_delete`, `rowReplacedWhileWaitingOnTheSlot_…`) pin the call order only. Mockito cannot show persistence-context behaviour, so the integration pair in I1 is the real proof.
- **Missing:** the concurrent logo confirm (M4).
