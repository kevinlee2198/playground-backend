# Plan U3: database-reviewer pre-implementation review

I reviewed `.claudedoc/0105-upload-hardening/plan-U3.md` against backend `main` @ `3662541e`, acting as `database-reviewer` with `postgres-patterns` and `jpa-patterns`. The scope is D6, D7, D8, D9, D10 and Task 6/8 tests. The SDL, Tika, the presign and the client are out of scope.

**Verdict: APPROVE WITH CHANGES.** The core of D7 and D8 is correct, and I checked it on real Postgres: a transaction-scoped advisory lock taken before the "current row" read, a bulk delete before the promote, and the partial unique index as a backstop. D6 is the right shape for a local-only app. Its numbers are wrong, though: the row lock can outlast the waiters' `lock_timeout`, and the pool-starvation residual is understated. Apply I1 before Task 5 and I2 before Task 6. The Minors are plan text or one-line test edits.

**Counts: Critical 0, Important 2, Minor 9.**

**Verified on a throwaway `postgres:18` (18.6) container, since removed:**
- The `lockOwnerSlot` SQL runs as written. It also runs as a prepared statement with a `varchar` first parameter, which is how pgjdbc binds a `String`. It returns `1` and takes one `advisory ExclusiveLock`, which is gone after `COMMIT`.
- Partial unique index: `UPDATE` (promote) before `DELETE` (old) fails with `duplicate key value violates unique constraint "resource_metadata_single_current_uidx"`. `DELETE` then `UPDATE` succeeds. Two PERMANENT `GAME_MEDIA` rows for one owner are accepted, and so is a REQUESTED avatar beside a PERMANENT one.
- Two sessions ran the D7 sequence, each holding its own pending row lock. The second waits on the advisory lock (`wait_event = advisory`, and `pg_blocking_pids` names the holder). Under READ COMMITTED it then sees the first one's promoted row, deletes it, and promotes its own: one PERMANENT row. Under REPEATABLE READ the same sequence fails with `could not serialize access due to concurrent update`.
- An advisory-lock waiter honours `lock_timeout` and fails with `55P03 canceling statement due to lock timeout`.
- `EXPLAIN ANALYZE` on 270k synthetic rows. Results are under Q4 and M7.

**Not verified:**
- No Gradle tests were run.
- Hibernate's rendering of the native query and of `deleteAllInBatch` was not observed. It is inferred from Spring Data and Hibernate behaviour.
- AWS SDK retry and timeout semantics come from SDK documentation, not a run.

## Findings

### Important

**I1. D6: the timeout arithmetic is per call, but verify makes two or three calls inside the row lock. The lock can outlast the 10 s `lock_timeout`, and the residual is the whole app's pool, not "2 confirms per second".** (D6, O2, Task 5 `S3Configuration`)

- `apiCallTimeout(5s)` bounds **one** API call, including its retries. Inside the row lock, `UploadVerifier` makes these calls in sequence:
  - `HEAD`
  - the ranged `GET`
  - on `CONTENT_MISMATCH`, also the synchronous `deleteObject` (Task 4 step "reject")
- A slow S3 that still succeeds just under the timeout gives these worst-case holds:

  | Path | Row lock and transaction | DB connection |
  |---|---|---|
  | Accept | ≈10 s | ≈10 s |
  | Mismatch | ≈15 s | ≈15 s |
  | Avatar replace | ≈10 s | ≈15 s, because the after-commit `deleteObject` (`ResourceServiceImpl.java:229-246`) runs on the request thread before Spring releases the EntityManager. It holds no lock but does hold the connection |

  D6 says "well under the 10 s `lock_timeout`" and "holds a pool connection for up to 5 s". Both are off by 2-3×.
- **What waiters see.** `lock_timeout` only bounds waiting, so a waiter behind a 10-15 s holder fails with `55P03` (verified). Spring translates that to `CannotAcquireLockException`, a `PessimisticLockingFailureException`. `GraphQLExceptionAdvice` has no handler for it (the handlers are at `:29-128`), so the caller gets a top-level `INTERNAL_ERROR`.
- **Waiters on a pending row.** D6 lists three, misses one, and understates the cleanup case:
  - the uploader's double-submit: `INTERNAL_ERROR` instead of `ResourceNotFoundError`
  - a stranger's probe: `INTERNAL_ERROR` instead of not-found. That is a distinguishable response for "confirm in flight", which is worse than the timing leak D6 accepts
  - **`deleteResource` on the uploader's own REQUESTED avatar row**, which D6 does not list (`findById` has no status filter, `:197`)
  - the nightly cleanup. Its run is **one** transaction across every batch (`:274-299`), so one timed-out row lock rolls back the whole night's row deletes, after earlier batches' S3 deletes already ran. It heals the next night (S3 deletes are idempotent), but the job fails. See M1.
- **Pool.** Hikari has 10 connections (`application.yaml:9-12`), virtual threads are on, and `connectionTimeout` is the default 30 s. In a brownout, 10 in-flight confirms take **every** connection for 10-15 s, so all other GraphQL reads and writes queue and then fail with `SQLTransientConnectionException`. That is app-wide starvation, not a confirm-throughput ceiling.

**Is an alternative safer?**
- **Two-phase confirm** is safer for the pool. It works like this:
  - Transaction 1 does lock, authorization and lifecycle checks, then commits.
  - S3 verification runs with no transaction.
  - Transaction 2 re-locks the row with `findWithLockByIdAndResourceStatus(REQUESTED)`, re-runs the cheap lifecycle checks and promotes.

  Write-once makes the gap between verify and promote mostly benign, because stored bytes cannot change. One hole remains: the cleanup can delete the object and then roll back its row delete (above), so transaction 2 would promote a row with no bytes unless it re-HEADs. Its cost is what D6 says: each of the three owning modules re-runs its checks. **I agree with deferring it** while nothing is deployed.
- **A status-conditional UPDATE** (`... SET resource_status='PERMANENT' ... WHERE id=? AND resource_status='REQUESTED'`, checking the row count) is **not worth it**. It removes the row lock during S3 but not the connection hold, and the connection hold is the real cost. Losing the pre-lock also means two concurrent confirms of the same row both do the S3 I/O. The chat path already relies on the pre-lock (`ChatMessageServiceImpl.java:243-251`).

**Plan changes (keep single-phase D6):**
1. **Budget the sum, not each call.** Set the S3 client to `apiCallAttemptTimeout(1s)` and `apiCallTimeout(2s)`. HEAD + GET + mismatch delete is then at most about 6 s, comfortably under the waiters' 10 s. `S3ConfigurationTest` asserts these values. The nightly `deleteObjects` of 1,000 keys is normally well under 1 s. If 2 s is too tight there, set a per-request `overrideConfiguration(o -> o.apiCallTimeout(...))` on `deleteObjects` only.
2. **Rewrite the D6 "Accepted residuals":**
   - "Inside the row lock, a confirm makes 2 S3 calls (3 on a mismatch), each bounded by `apiCallTimeout`, so the lock is held for at most about 6 s."
   - "A waiter that exceeds `lock_timeout` gets a top-level `INTERNAL_ERROR`."
   - "In an S3 brownout, 10 concurrent confirms can hold every Hikari connection for up to about 6 s (8 s with a replace's after-commit delete), stalling all DB traffic, not just confirms. Two-phase confirm (Later) removes this."
3. Add `deleteResource` (REQUESTED profile row) to D6 "Who waits on it".
4. O2: restate it as "per call; the verify sum is at most 3 × `apiCallTimeout`".

**I2. D7 leaves three things implicit, and each one, if done the other way, silently breaks "exactly one PERMANENT row".** (D7, Task 6 Interfaces)

1. **READ COMMITTED is load-bearing.** The second confirm only sees the first one's committed promote because its `SELECT` after the advisory lock takes a fresh snapshot. Under REPEATABLE READ it errors instead (verified above). Nothing in the codebase sets an isolation level today (I grepped `src/main`), so this is a documentation point. State it in the `lockOwnerSlot` Javadoc and in D7: "Requires READ COMMITTED: the read after the lock must see the previous holder's commit."
2. **A call outside a transaction is a silent no-op.** Spring Data runs interface query methods in their own read-only transaction when no transaction is active. Calling `lockOwnerSlot` outside a transaction would take and release the lock within one statement, and nothing would fail. Annotate it `@Transactional(propagation = Propagation.MANDATORY)` so that misuse throws, matching `verifyAndPromote`.
3. **Which owner id.** "`lockOwnerSlot(purpose.name(), ownerEntityId)`" does not say whether that is `pending.getOwnerEntityId()` or the post-link owner. The index is on the **final** `owner_entity_id`. In U3 every single purpose passes `linkOwnerEntityId = null`, so this is not live, but a U4 logo path that links would lock and read the wrong slot. Plan text: "the slot and the previous-row lookup use `linkOwnerEntityId != null ? linkOwnerEntityId : pending.getOwnerEntityId()`". Alternatively, throw `IllegalStateException` when a single purpose passes a link owner.

Also add to D7, for the simplifier pass: "Do not replace `deleteAllInBatch` with `deleteAll`/`delete` or a derived `deleteBy…`. Those queue per-entity DELETEs, which Hibernate flushes after the promote's UPDATE, and that trips the index." `avatarReplace_onConfirm…` catches the regression only because it runs on real Postgres.

### Minor

**M1. Stale cleanup: use `SKIP LOCKED` now that confirms hold the row lock across S3.** (D6 "Who waits", D10, Task 8)
- `DB-R` says "SKIP LOCKED for queues", and the cleanup is a queue worker. With `@QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))` on `findWithLockByResourceStatusAndCreatedDateBefore`, Hibernate renders `for no key update skip locked`. The value -2 is SKIP LOCKED, not the forbidden 0/NOWAIT of `GameRepository:34`.
- A row being confirmed is skipped and comes back the next night, or is gone because it was promoted. The cleanup then never waits, and never fails the night's run on `lock_timeout`.
- I verified on PG 18 that the plan is unchanged (`Limit → LockRows → Index Scan`).
- Test impact: `rowPromotedByConfirmFirst_isSkipped_andTheRestAreStillDeleted` (`StaleResourceCleanupIntegrationTest:85`) waits for the cleanup to block (`awaitCleanupBlockedOnRowLock`). Rewrite it as: hold the row lock, run the cleanup to completion, assert `BATCH_SIZE + 2` deleted, the locked row still present and its key not deleted.
- Assert the rendered SQL contains `skip locked`. If the seat prefers to keep U2 M3's waiting behaviour, I1's 6 s budget is enough and this becomes optional.

**M2. Task 8 breaks an existing unit test and does not list it.**
- `ResourceServiceImplDeleteTest.cleanupStaleResources_deletesObjectsThenRows` (`:215-227`) verifies `deleteAll(batch)` with the `Window`. After D10, `deleteAll` receives the filtered list, so that verification fails.
- Add the file to Task 8's Files and `git add`, and change the verification to `deleteAll(List.of(row))`.
- Mockito returns an empty `Set` for the new `Set<String>` return type, so the rest of the test holds. The integration stub already returns `DeleteObjectsResponse.builder().build()` (`StaleResourceCleanupIntegrationTest:60-68`), so `errors()` is non-null.

**M3. D10: the retry set is bounded only by how long failures persist. Make it observable and test the retry.**
- The query shape is fine. Keyset paging advances past kept rows, so one run never revisits them and cannot loop. Kept rows stay locked until the run ends, which is harmless.
- S3 returns success for a missing key, so a per-key error means a real failure: AccessDenied, InternalError or SlowDown. A transient error clears the next night. A persistent one, such as a bucket policy or object lock, usually hits **every** key. Every stale row is then kept and re-sent nightly, and the set grows without bound. Before D10 that growth was hidden in S3; now it is visible in the DB, which is better.
- Plan changes:
  - Log the distinct S3 error codes, not keys: `stale_object_delete_failed count={} codes={}`, where codes are `S3Error.code()` values.
  - Add `StaleResourceCleanupIntegrationTest.keptRow_isDeletedOnTheNextRun`: the first run reports the key as failed, and the second run, with S3 OK, deletes it.
  - D10 should also say that a kept row stays confirmable by its uploader, because confirm has no age check and the bytes are re-verified. That is acceptable.

**M4. The D8 index test can pass on the wrong constraint.** `secondPermanentRow_sameOwner_isRejectedExactlyForSinglePurposes` asserts only `PersistenceException`. A reused key would trip `resource_metadata_key_uq` instead. Mirror `duplicateKey_isRejected` (`ResourceMetadataRepositoryTest:131-139`) with `.hasMessageContaining("resource_metadata_single_current_uidx")`, and use `assertThatCode(...).doesNotThrowAnyException()` for the non-single arm. Do not add an `@Index` for this index to `ResourceMetadata`: JPA cannot express the `WHERE` clause, and `ddl-auto: validate` ignores indexes anyway.

**M5. `lockOwnerSlot`: bind one parameter and build the slot key in Java.** Use `select 1 from pg_advisory_xact_lock(hashtextextended(:slotKey, 0))` with `slotKey = purpose.name() + ":" + ownerEntityId`.
- It runs as written (verified), but the single parameter drops the `cast` and the `||` type resolution, and keeps the gate and the service on one derivation.
- Keep `select 1 from …`: selecting the `void` result directly makes Hibernate map a JDBC `OTHER` column.
- **Key and collisions:**
  - `hashtextextended(text, 0)` returns `bigint`, so the key uses the single-bigint advisory key space. That space does not overlap the two-`int4` space.
  - The only other advisory user is Flyway's migration lock, a constant bigint held only at startup. There are no `advisory` hits in `src/`, Quartz uses `qrtz_locks` row locks, and Modulith uses none.
  - A 64-bit collision is negligible and, as D7 says, only adds waiting.
  - `hashtextextended` is an internal hash-support function, but the key is never persisted, so stability across versions does not matter. It only has to agree within one server.
- **Scope:** transaction-scoped is correct. A session lock would leak to the next borrower of a pooled connection if an exception skipped the unlock.

**M6. Lock order and the concurrent `deleteResource` edge.**
- D7's order holds, and I found no cycle. Replace takes the pending row, then the slot, then old rows by bulk DELETE. `deleteResource` takes one row and no slot. Cleanup takes REQUESTED rows only, in `ORDER BY id`. No path takes the slot and then a pending row.
- One residual: "Remove photo" (`deleteResource` on the current avatar) racing a replace confirm that deleted the same row first. `deleteResource`'s `em.remove` then flushes a DELETE that waits, re-checks and affects 0 rows. Hibernate's row-count check should then throw (expected, not run here), giving a top-level `INTERNAL_ERROR` on a click whose intent was already met.
- The reverse order is clean: the bulk delete does not check row counts.
- Accept it, and list it in the PR. It needs a user to click Remove while their own upload confirms.

**M7. `resource_metadata_cleanup_idx` is not used by the cleanup query.** This is pre-existing, so it is optional for U3.
- On PG 18 with 270k rows and 20k stale, `... WHERE resource_status=? AND created_date<? [AND id>?] ORDER BY id FETCH FIRST 1001 ROWS ONLY FOR NO KEY UPDATE` picks `Index Scan using resource_metadata_pkey` with both predicates as a filter (`Rows Removed by Filter: 250000`), under both generic and custom plans, whether or not `cleanup_idx` exists.
- Keyset paging keeps it linear: one pass over the id range per night. That is fine for a nightly job, and the index adds write cost for nothing.
- `(resource_status, id)` was picked by the custom plan (`Index Cond: resource_status = 'REQUESTED'`) but not the generic one.
- Recommendation: leave V1 as is in U3, and add one line to Task 9's "flagged for later": "replace `cleanup_idx` with `(resource_status, id)`, or drop it".

**M8. The after-commit delete of a replaced avatar is a permanent orphan when it fails.**
- D10's premise note says that path "already logs failures". Logging is not retrying: the row is gone, so no job will ever find the object.
- This is the same accepted pattern as `deleteResource`. State it as an accepted residual in D10, and add "a `DELETING` tombstone status swept by the D10 retry" to Later if orphans ever matter.

**M9. Test-realism gaps in Task 6.** The concurrency design is genuinely concurrent.
- `AbstractIntegrationTest` is `RANDOM_PORT` with real HTTP request threads against the shared `postgis/postgis:18-3.6` Testcontainer.
- `GameRowLockGate` holds the lock on its own connection and transaction.
- `awaitWaiters` uses `pg_blocking_pids`, which I verified reports advisory waiters.
- If the slot were missing, `awaitWaiters(2)` would time out. If the read happened before the lock, the second commit would hit the index (`BAD_REQUEST`).

Tighten these:
- **`concurrentAvatarConfirms_leaveExactlyOnePermanentRow`:** add a second variant where the user already has a current avatar P. Both confirms then wait with P visible, which is the case where a read-before-lock bug deletes P twice and still violates the index. Which confirm commits first is not deterministic, so assert:
  - both responses are `ConfirmUploadResponse`
  - exactly one PERMANENT row exists
  - `deleteObject` was called with the key of each row that is no longer present: P, and the first committer's row
- **`lockOwnerSlot_returnsOne`:** also assert `select count(*) from pg_locks where locktype = 'advisory' and pid = pg_backend_pid()` = 1 inside the test transaction. That proves the lock is actually taken, which "returns 1" does not.
- **Task 6 Step 1, `GameRowLockGate.forOwnerSlot`:** the lock step through the repository joins the `TransactionTemplate` transaction, and `holderPid` reads on the same connection, as `forResourceMetadata` does. That is fine as planned.

## Q1. Two concurrent avatar confirms: is exactly one PERMANENT row guaranteed?

**Yes, given I2.1 (READ COMMITTED) and the planned order.**

| Step | T1 (pending A) | T2 (pending B) |
|---|---|---|
| 1 | `FOR NO KEY UPDATE` on A, authorization, S3 verify | `FOR NO KEY UPDATE` on B, authorization, S3 verify (in parallel, different rows) |
| 2 | advisory slot acquired | waits on the slot, bounded by `lock_timeout` but held only for milliseconds, since T1 does no S3 under it |
| 3 | reads P (or nothing), bulk DELETE P, promote A, commit (flush runs while the slot is held) | |
| 4 | after commit: S3 delete of P | slot acquired; fresh snapshot sees A PERMANENT |
| 5 | | bulk DELETE A, promote B, commit; after commit: S3 delete of A |

- **What the "loser" sees.** Both get `ConfirmUploadResponse`. T1's response names A, which T2 deletes milliseconds later, so T1's client may briefly show A's presigned URL before it 404s. The next `profilePicture` read returns B. That is acceptable for a double-click or two-tab case. Say it in PO-U3-5.
- **Visibility before release** is guaranteed: Postgres makes the commit visible before it releases the transaction's locks (verified in step 4).
- **Backstop.** With the slot in place, nothing reaches the index. Without the slot, the second commit fails with `DataIntegrityViolationException` and a top-level `BAD_REQUEST` (`GraphQLExceptionAdvice:79-92`), as D7 says.

## Q2. Flush order and the bulk delete

Correct as planned.
- Hibernate's action queue runs inserts, then updates, then deletes. A queued `em.remove(P)` with a dirty `pending` would therefore emit `UPDATE` before `DELETE`, and the non-deferrable unique index rejects that (verified).
- `deleteAllInBatch(Iterable)` executes a JPQL bulk DELETE immediately. Before it runs, Hibernate auto-flushes what is dirty, and `pending` is still unmodified at that point, which is the plan's point.
- `previous` stays managed but is not dirty, so it emits nothing at commit.
- The advisory native query also auto-flushes under JPA rules, which is harmless for the same reason.
- `profilePicture` and logos have no FK children (only `game_media.resource_id` references `resource_metadata`), so skipping JPA cascades is fine.

An alternative that removes the ordering trap is an `EXCLUDE USING btree (purpose WITH =, owner_entity_id WITH =) WHERE (...) DEFERRABLE INITIALLY DEFERRED`. It is not needed, and the partial unique index is simpler.

## Q3. Partial unique index definition

`CREATE UNIQUE INDEX resource_metadata_single_current_uidx ON resource_metadata (purpose, owner_entity_id) WHERE resource_status = 'PERMANENT' AND purpose IN (...)` is correct.
- Keep `purpose` in the key so logo owner ids from different tables cannot collide.
- The predicate excludes REQUESTED rows, so a pending replacement can sit beside the current one (verified), and it excludes the multi-row purposes.
- Both predicate columns already appear in `cleanup_idx` and `owner_idx`, so the change does not make any update ineligible for HOT. `resource_status` already blocks HOT.
- V1 does not use `IF NOT EXISTS` anywhere, so keep V1's style rather than the skill's.
- The enum parameterized test pins the literals (M4).

## Q4. `getCurrentByOwners` (D9)

The shape is sound, and no new index is needed. `EXPLAIN ANALYZE` of `purpose = ? AND owner_entity_id IN (...) AND resource_status = ?`:
- **Custom plan** (pgjdbc's first executions plan with the values bound): `Index Scan using resource_metadata_single_current_uidx`, `Index Cond: purpose = 'USER_PROFILE_PICTURE' AND owner_entity_id = ANY(...)`, 4 buffers for 10 owners.
- **Generic plan:** the partial predicate cannot be proven from `$1`, so it uses `Index Scan using resource_metadata_owner_idx` with `Filter: resource_status = $2`, which also bounds the scan to the owners.

The `List` finder is better than the old 1,001-row `Window`, which could truncate. The IN list is bounded by the users in one response, with at most one row per owner. A `HashMap` is safe because the index guarantees uniqueness. The single-owner read in `replaceCurrent` also uses the partial index (`rows=1`, 7 buffers). An optional nicety is to short-circuit an empty `ownerEntityIds` with `Map.of()`.

## Q5. Indexes and constraints the plan adds or relies on

| Object | Used by | Status |
|---|---|---|
| `resource_metadata_single_current_uidx` (new) | backstop; `getCurrentByOwners` and `replaceCurrent` under custom plans | Correct (Q3, M4) |
| `resource_metadata_owner_idx` | `getCurrentByOwners` generic plan, game and chat batches | Keep |
| `resource_metadata_cleanup_idx` | intended for the cleanup, but the planner ignores it | M7 |
| PK | `lockPendingUpload`, cleanup's actual plan | Fine |
| `resource_metadata_key_uq` | D5 (one key, one row) | Unchanged |
| `game_media_resource_idx` | RI cascade when replace or cleanup deletes rows | Present (U2 H1 landed) |

No FKs are added, so the FK-coverage guard is unaffected. I found nothing missing for U3.
