# Database review of plan-B1a-3 (3a and 3b in detail, 3c data-model direction only)

Reviewer role: `.claude/agents/database-reviewer.md` (present; used as is). Read-only review of `plan-B1a-3.md` (uncommitted, revision 1) against the worktree at `2c880027`, `V1__initial_schema.sql`, Spring Data JPA 4.2.0, Hibernate 7.4.15, spring-graphql 2.1.0 and Spring Boot 4.2.0 jars from the Gradle cache. Written 2026-12-15.

**Measurements.** Throwaway container `b1a3-dbreview` running `postgis/postgis:18-3.6` (PostgreSQL 18.3; V1 needs PostGIS for its `geography` columns, so the plain `postgres:18` image could not load it), defaults (`max_connections` 100, `max_locks_per_transaction` 64). V1 loaded unchanged, then seeded like the plan's recipe: 50,000 users; 500,500 follows, of which account 1 has 20,500 followers (20,000 spread over time plus 500 sharing one timestamp, as a bulk approve writes them); 10,500 blocks: viewer 50000 blocks the 300 newest pre-tie followers of account 1, viewer 49999 is in 5,000 blocks (2,500 each direction), plus 5,200 random. Scripts and raw output: `/tmp/claude-1000/s/469229652006/scratchpad/b1a3-db/` (`seed.sql`, `counterparts.log`, `counterparts-ios.log`, `lists.log`, `lists2.log`, `params.log`, `ne.log`, `lockcount.log`, `crossB.log`, `sessA.log`/`sessB.log`, `dlA.log`, `tiny.log`, `tiny3.log`, `misc.log`). Container stopped at the end.

## Verdicts

| PR | Verdict | Why |
|---|---|---|
| **B1a-3a** | **Build after fixes** | The pair-lock design is sound: key derivation, placement before the reads that matter, READ COMMITTED visibility after the lock (measured), and no lock cycle with the row locks these transactions take. One Important fix: `bulkApprove` takes one advisory lock per pending request in one transaction, and the shared lock table runs out at about 14,000–16,000 (measured), failing the bulk approve and other sessions' advisory locks with it. Several Minor fixes to tests and to two queries. |
| **B1a-3b** | **Build after fixes** | The keyset indexes are right and serve both lists in both directions with no Sort (measured). Three Important fixes: filter with `NOT EXISTS` against `user_block` instead of `NOT IN (ids)`; update `FollowRepositoryTest`'s fixture, which `NOT NULL` breaks; set `enable_bitmapscan = off` in the plan-shape tests, which otherwise show a Sort on an unanalyzed table. One Important pre-existing fact to record: Spring Data's keyset predicate is a filter, not an index condition, so deep pages cost in proportion to their depth. |
| B1a-3c | Direction fine | Scoped `HiddenUser` handles are computed (MAC), so there is no schema change. One open decision in M10. |

No Critical findings.

## Findings

### Important

**I1 (3a, Task 2). `bulkApprove` takes an unbounded number of pair locks in one transaction; the shared lock table runs out.**
- Evidence (measured, `lockcount.log`, `crossB.log`): one transaction taking `pg_advisory_xact_lock(hashtextextended('user-pair:…', 0))` succeeds for 14,000 keys and fails at 16,000 with `ERROR: out of shared memory / HINT: You might need to increase "max_locks_per_transaction"`. Advisory locks never use the fast path, so they all live in the shared table (about `max_locks_per_transaction × MaxBackends` slots, shared by every session). While one session held 12,000, a second session taking 3,000 failed with the same error.
- Concrete failure: a private account with ~15,000 pending requests switches to public; `BulkFollowEventListener` → `bulkApprove` fails and rolls back. `@ApplicationModuleListener` leaves the publication incomplete, and nothing republishes it (`application.yaml` sets no republish-on-restart), so every request stays pending on a public profile. While a bulk approve holds thousands of locks, follows, blocks and resource-slot locks (`ResourceMetadataRepository.lockOwnerSlot`) elsewhere can fail. Each wait is also bounded by `lock_timeout = '10s'` (`application.yaml:12`), and a bulk approve holding many pairs for seconds makes the 10 s timeout reachable for every follow or block touching those pairs.
- Deadlock check (asked): taking the bulk's locks in one global order before any write leaves no cycle. Each statement that follows takes only `KEY SHARE` on `playground_user` (FK checks, compatible with each other), unique-index entries for the same pair, or `follow_request` rows of the same pair. No code takes `FOR UPDATE` on `playground_user` or deletes users. Sorting alone is not enough, though, because the count is unbounded.
- Change to the plan (PD5 `bulkApprove`, Task 2 Step 3 and tests):
  - Process in chunks of at most 100 pairs, **each chunk in its own transaction**. Make the listener a loop with no transaction that calls a `@Transactional` `approvePendingBatch(targetId, 100)` until it returns 0. Each chunk: read up to 100 pending requests (`findByTarget_Id` with `Limit` and order by id), lock their pairs, claim them with a delete that returns the claimed requester ids (see M2), `insertIgnoreDuplicate` follows for exactly those ids, then publish the batch's approvals.
  - Take a chunk's locks in **one statement**, ordered by the 64-bit hash (M3). Today each lock is one round trip, which for 15,000 locks is seconds of holding.
  - Add a test: 250 pending requests with batch size 100 → three transactions, all 250 followed, none left. Keep `blockHolds_bulkApproveWaits_othersFollowed_blockedOneNot`.

**I2 (3b, Task 4 / PD7). Filter the follower lists with `NOT EXISTS` against `user_block`, not `NOT IN (:ids)`.**
- Evidence (measured; `lists.log`, `lists2.log`, `params.log`, `ne.log`; account 1's followers, page of 21):

  | Form | Viewer | Execution | End-to-end incl. parse/plan | Buffers |
  |---|---|---|---|---|
  | `follower_id NOT IN (300 literals)` | 50000 | 0.08 ms (page 1), 3.8 ms (depth 15,000) | planning 0.6 ms | 4 / 203 |
  | `NOT IN (5,000 literals)` | 49999 | 0.2 ms (page 1), 3.5 ms (depth 15,000) | planning 6.4–7.7 ms | 4 / 203 |
  | `NOT IN ($2..$5001)` prepared, 8 executions | 49999 | n/a | **8.7–19.1 ms per execution** | n/a |
  | two `NOT EXISTS` probes on `user_block_blocker_blocked_ux`, prepared, 8 executions | 49999 | 0.17 ms | **0.48–1.8 ms per execution** | 88 |
  | `NOT EXISTS`, cursor just before 300 blocked rows | 50000 | 0.63 ms | — | 661 (vs 19 for `NOT IN`) |

- Why it matters long term:
  1. **Hard limit.** Hibernate 7.4.15 renders a collection parameter as one bind per element (`AbstractSqlAstTranslator.visitInListPredicate`; read, not run), and the PostgreSQL protocol's 16-bit parameter count caps a statement at 65,535. PD2 makes the block set unbounded "by design", so an account in more than 65,535 blocks gets an error on every follower list it reads.
  2. **Per-page cost grows with the viewer's block count** (parse, bind and plan of the list): 9–19 ms at 5,000 against under 2 ms flat.
  3. **One SQL string per set size**, so the pgjdbc server-prepared statement cache and Hibernate's cache churn.
  4. **The list is decided in the list's own snapshot.** `NOT IN` uses a set loaded possibly long before; after Task 1 that is once per subscription event, and for HTTP once per operation.
- What `NOT IN` does better, honestly: when a page crosses many blocked rows, `NOT EXISTS` does two index probes per scanned row (661 buffers vs 19 across 321 rows). Both stay well under 1 ms.
- The plan's reason for rejecting `NOT EXISTS` ("keeps derived keyset scrolling") does not hold. `JpaSpecificationExecutor<Follow>.findBy(spec, q -> q.sortBy(sort).limit(n).scroll(position))` scrolls by keyset the same way (`KeysetScrollSpecification`), keeps `Window`/`hasNext`, and needs no empty-set branch. `RepositoryQueryNamingConventionsTest` does not apply to Specifications.
- Change to the plan (PD7, Task 4 Steps 1 and 3, File map):
  - Replace the two `NotIn` derived queries with a `FollowRepository extends JpaSpecificationExecutor<Follow>` and one Specification factory, `notInABlockWith(viewerId, side)`, giving two correlated `NOT EXISTS` subqueries on `UserBlock` (`blocker = viewer and blocked = row.side`; `blocker = row.side and blocked = viewer`). When there is no viewer (anonymous, or no context), use the plain query.
  - `getFollowers`/`getFollowing` take the viewer id instead of the set.
  - Plan-shape test: assert `Nested Loop Anti Join` (or `Anti Join`), `Index Only Scan using user_block_blocker_blocked_ux`, the keyset index name, and no `Sort`.
  - Mutation "use the filter for followers only" still applies.

**I3 (3b, Task 4). `follow.created_date NOT NULL` breaks `FollowRepositoryTest` as it stands.**
- Evidence: `FollowRepositoryTest.insertFollow` (`:287-292`) inserts `follow (follower_id, following_id)` with no `created_date`, and `setUp` calls it four times (`:40-43`). After the V1 change, every test in the class fails in `setUp` with a not-null violation. This is not a RED the plan intends.
- How the column is filled today (checked): the entity sets it through the field initializer `createdDate = Instant.now()` in `AbstractTimestampEntity`. `@CreatedDate` there is inert, because only `AbstractAuditingEntity` registers `AuditingEntityListener`. `insertIgnoreDuplicate` writes `now()`. There is no seed data; V1 is the only SQL file, and no other test inserts into `follow` natively. So production paths are safe.
- Change: in the Task 4 file map and Step 3, update `insertFollow` to bind an explicit `created_date` (strictly increasing, e.g. `timestamptz '2026-01-01' + n minutes`), so the existing `withDescOrdering` tests can also be pointed at the real sort, `createdDate desc, id desc`, instead of `id`. Keep `NOT NULL` with no default, matching `follow_request.created_date` (V1 `:318`). `createdDate_notNull` then inserts an explicit `NULL`.
- Ties (asked): a bulk approve writes every follow in one transaction with the same `now()` (transaction start). The seeded 500-row tie group pages correctly because `id DESC` breaks ties and `id` is the primary key, so the order is total and the cursor (`createdDate`, `id`) is unique (measured, `lists2.log`: cursor at offset 499 inside the tie group). Java `Instant.now()` has nanoseconds and PostgreSQL rounds to microseconds, but cursors are built from rows read back from the database, so the round trip is exact.

**I4 (3b Task 4, and 3a Task 1). The plan-shape tests as written show a `Sort` on an unanalyzed test table.**
- Evidence (measured, `tiny.log`, `tiny3.log`, a fresh V1 database with 6 follows, never analyzed, like a test database after truncation):
  - with only `SET LOCAL enable_seqscan = off` (as Global Constraints line 69 says), both list queries plan `Limit → Sort → Bitmap Heap Scan`, so `notInQueries_planUseTheKeysetIndexes_noSort` fails with the right index in place;
  - with `enable_seqscan = off` **and** `enable_bitmapscan = off`, both give `Limit → Index Scan` (and `Index Scan Backward` for `last`/`before`) on the new indexes with no Sort.

  The precedent the plan cites does exactly this (`GuestParticipantRepositoryTest:194-195`).
- Change: Global Constraints line 69 and both plan-shape tests set `enable_seqscan = off` and `enable_bitmapscan = off`. Add a backward-direction case (`ASC` order with the reversed keyset predicate) to Task 4's plan-shape test, so the `last`/`before` claim is pinned.

**I5 (3b, pre-existing; record it). Spring Data's keyset predicate is a Filter, so deep pages scan everything before the cursor.**
- Evidence: Spring Data JPA 4.2.0 `KeysetScrollDelegate` builds `(created_date < :c) OR (created_date = :c AND id < :id)` (bytecode: `QueryStrategy.compare` per sort key, `and`, then `or`). PostgreSQL 18 does not turn that into an index condition. Measured on account 1 at depth 15,000 (`lists.log`): `Index Cond: (following_id = 1)`, `Filter: … OR …`, `Rows Removed by Filter: 15001`, 203 buffers, 3.8 ms. The row-value form `(created_date, id) < (:c, :id)` is an `Index Cond`: 4 buffers, 0.09 ms. The cost is linear in depth (a 200,000-follower account's last page is about 40 ms), and it applies to every keyset list in the app, not only these two.
- The plan's expectation ("index scan … with a filter, `Limit`, no `Sort`, under 5 ms") holds at 20,000 rows. It should say that the filter includes the cursor and that the cost grows with depth, so the PR description does not claim a constant-time seek.
- Change: state this in PD7 and Task 4 Step 4, and add an app-wide follow-up to "Not in these pull requests": emit row-value keyset predicates, for example a small custom scroll that uses Hibernate's HQL tuple comparison, for the lists that can grow large (followers, following, notifications, chat). Not a blocker for 3b; the new indexes remove today's top-N heapsort over the whole follower set (measured before: 20,200 rows, 6.8 ms).

### Minor

**M1 (3a, Task 2). Delete the public path's after-save re-check, or mutation 1's integration test passes.** `FollowServiceImpl:118-123` re-checks the block after `save`. Under mutation 1 (lock moved after the block check), the follow thread's first check passes on the uncommitted block, it waits on the lock, and after release the kept re-check sees the committed block and refuses. So `blockHolds_publicFollowWaits_refused_noFollow` stays green and only the unit `InOrder` test catches the mutation. Under the lock the re-check is dead code. Change: PD5 `followUser` adds "remove the after-save re-check (`:118-123`)". Then mutation 1 fails the integration test too, as the plan claims.

**M2 (3a, Task 2). Claim requests with a counted delete after the lock, and lock `decline` and `cancel` too.**
- `existsById` followed by `em.remove` at flush leaves a window against the unlocked `decline`/`cancel` (`FollowRequestService:117-141`):
  - approve sees the row, decline deletes and commits, approve's flush deletes 0 rows → `StaleStateException` (the plan's own found-not-fixed item);
  - a bulk approve inserts the follow, then its delete waits on `cancel`'s row lock → the requester follows despite cancelling.
- Change:
  - Add `@Modifying` `deleteByIdAndTarget_Id` returning `int` (and, for a chunk, a native `delete … where target_id = :t and requester_id = any(:ids) returning requester_id`), run after the lock; 0 means not found.
  - Insert the follow with `insertIgnoreDuplicate`.
  - Take `userPairLock.lock` first in `decline` and `cancel`.

  That costs four lines and closes the StaleState item instead of listing it.

**M3 (3a, Task 2). Order a multi-pair lock by the lock's own 64-bit key, in one statement.** PostgreSQL locks the hash, not the string. Sorting strings is a consistent global order only if no two strings collide. On a collision, two bulk transactions can take the same two locks in opposite orders. PostgreSQL detects this after `deadlock_timeout` (1 s; measured in `dlA.log`: `ERROR: deadlock detected … advisory lock [db, hi, lo, 1]`) and aborts one, so the outcome is a retry-less failure, with negligible probability. Change: `lockPairs(String[] keys)` runs `select count(pg_advisory_xact_lock(k)) from (select distinct hashtextextended(x, 0) as k from unnest(cast(:keys as text[])) x order by k) s`. That is one round trip, ordered by the real key and deduplicated by key. `lockAll_locksInAscendingKeyOrder_eachOnce` then checks the keys sent, not call order.

**M4 (3a, Task 2). `lock_isMandatory_noTransaction_throws` cannot work as a Mockito unit test.** `@Transactional(propagation = MANDATORY)` is enforced by the Spring proxy only. Change: put `MANDATORY` on `UserBlockRepository.lockPair`, as `ResourceMetadataRepository.lockOwnerSlot` does (`:52-55`), and test it in the repository test with a `NOT_SUPPORTED` `TransactionTemplate`, as `ResourceMetadataRepositoryTest:195-201` does.

**M5 (3a, Task 2). `GameRowLockGate` is package-private in `integration` (`GameRowLockGate.java:24`, `holding` at `:109`).** `UserBlockRepositoryTest` (`user.repository`) cannot use it, and `@DataJpaTest`'s rollback-only test transaction is the wrong place for a second committing thread anyway. Change: move `lockPair_secondTransactionOnTheSamePairWaits_otherPairDoesNot` into `FollowBlockRaceIntegrationTest`.

**M6 (3a, Task 1). Make both arms of the counterpart query index-only.**
- Measured (`counterparts.log`): the blocked-side arm reads the heap (`Bitmap Heap Scan`, 19 heap blocks for 2,500 rows), and `UNION` adds a `HashAggregate`: 2.6 ms and 35 buffers for a 5,000-row set. With `user_block_blocked_id_idx` changed to `(blocked_id, blocker_id)` and `UNION ALL` (`counterparts-ios.log`), both arms are `Index Only Scan` with `Heap Fetches: 0`: 1.3 ms and 26 buffers. At 300 blocks the times are 0.09 ms against 0.24 ms.
- `Set.copyOf` tolerates the duplicate a mutual block produces. That index still serves `fk_user_block_blocked`, `findPairsBetween` and the reverse probe.
- Change: V1 `:343` becomes `CREATE INDEX user_block_blocked_blocker_idx ON user_block (blocked_id, blocker_id);`, the query becomes `union all`, and `findCounterpartIdsOf_planUsesBothIndexes` names the new index and asserts `Index Only Scan` on both.

**M7 (3a, Task 1). Connections per event: no pool deadlock; keep the load lazy and off the publishing thread.**
- Checked: `GameEventPublisherImpl.publish` runs in `afterCommit` (`:52-57`) under `synchronized (sink)` (`:38-40`). Spring runs `afterCommit` before `cleanupAfterCompletion`, so the committing thread still holds its EntityManager and connection while it emits.
- Emission does not block on subscribers. graphql-java's ordered subscriber returns from `onNext` with a future, and Boot wires `applicationTaskExecutor` (virtual threads) into `AnnotatedControllerConfigurer` (`GraphQlAutoConfiguration`, `@Qualifier("applicationTaskExecutor")`), so `@SchemaMapping` and `@BatchMapping` methods, `GameEvent.game` included, run off the publishing thread. `GraphQLConfig` registers no other data fetchers.
- So the publisher needs no second connection, and S subscribers make S short checkouts on other threads. Under fan-out that means queueing behind Hikari's 10 (up to `connectionTimeout`, 30 s), not a deadlock. `gameEvents` already loads the game per subscriber per event, and the block set adds one more checkout unless its first read happens inside the `@Transactional` `getGames`.
- Two conditions to write into Task 1:
  1. `beginSubscribedFieldEvent` creates the context but must never load it. It runs on the publishing thread inside another transaction's `afterCommit`, with that transaction's EntityManager bound.
  2. `BlockedUserContextImpl` holds its monitor while it borrows a connection (`:32-37`). If the holder is outside a transaction and enough of the operation's threads are inside transactions waiting on the monitor, it stalls until `connectionTimeout`. Load first, then publish the result with a compare-and-set; two concurrent loads are harmless.

**M8 (3b). Two small corrections.** Hibernate 7.4.15 renders an empty in-list as `1=1` (negated) or `1=0` (`visitInListPredicate`), so PD7's "empty `NOT IN ()` not portable" branch is unnecessary. The point is moot with I2. The tech stack line says "Hibernate 6"; the build resolves 7.4.x.

**M9 (found, not fixed; add to the list).** If a private→public switch races `followUser`'s private path, a request can be created after `bulkApprove` read the target's requests, and it stays pending on a public profile. Pair locks do not cover it, because the switch takes no pair lock. A fix serializes on the target's `user_preferences` row: `FOR SHARE` in `followUser`'s private path and `FOR UPDATE` in the visibility change. I1's "loop until a batch returns 0" narrows the window but does not close it.

**M10 (3c direction).** Blocking deletes follow requests (E18) but not pending targeted invitations (`invitation`, V1 `:1605`, `invitee_user_id`). Decide in `plan-B1a-3c.md` whether a block also revokes pending targeted invitations between the two. If yes, invitation create, accept and redeem join the pair lock (multi-invitee `sendInvitations` → chunked and hash-ordered, per I1/M3). If no, Q-C's refusals are check-only, and a race ends like "invited, then blocked", which needs no lock. Scoped `HiddenUser` handles need no table or index.

**M11 (optional hardening).** Today all five inserting paths are covered (list below), but nothing stops a future writer from forgetting the lock. A cheap in-app guard: `UserPairLock` records locked pairs in a transaction-bound resource (`TransactionSynchronizationManager.bindResource`), and a `@PrePersist` entity listener on `Follow`, `FollowRequest` and `UserBlock` throws if the pair is not locked. The native `insertIgnoreDuplicate` would check explicitly. This makes a missed lock fail every test that writes.

## Item 1: the pair lock

**Key derivation.**
- **Order independence:** Java `min`/`max` before building the string; mutation 5 tests it.
- **Injective text:** the `:` separator makes `user-pair:1:23` and `user-pair:12:3` different strings (measured, they hash to different values).
- **Full 64 bits:** `hashtextextended` returns `bigint`, and `pg_advisory_xact_lock(bigint)` locks `[db oid, hi32, lo32, 1]` (seen in the deadlock DETAIL).
- **Shared key space:** within one database, the only other advisory user in the code is `lockOwnerSlot`, keyed `PURPOSE:id`, an uppercase enum prefix with no textual overlap. Flyway's migration lock is a fixed bigint taken at startup. Quartz runs with `isClustered: false` and the Modulith registry uses no advisory locks.
- **Collisions** only add waiting, plus the M3 ordering caveat.
- **Privacy:** the server log on a deadlock shows only the hash halves and the statement with `$1`.

**Lock before the first dependent read (READ COMMITTED, first-level cache).**
- Measured with two sessions (`sessA.log`, `sessB.log`): B blocked on the pair lock from 15.52 s to 17.49 s, A committed at 17.49 s, and B's next statement saw A's block. PostgreSQL ends the transaction in the proc array before it releases locks, so the next statement's snapshot includes the commit.
- `followUser`: only the two `getUserStrict` reads come before the lock, and nothing a block changes depends on them. The block check, existing follow, preferences and existing request all come after it and are JPQL queries, so each reads the database. Managed instances returned from the cache carry immutable columns only.
- `blockUser`: the lock is the first statement. The derived `deleteBy…` selects then removes, so it reads after the lock.
- `approve`: the request entity is read before the lock, but only its immutable requester and target are used; the re-read (or M2's counted delete) is after.
- `bulkApprove`: see I1 and M2.
- Hibernate auto-flushes before a native query, but nothing is pending at the lock point on any path.
- Open-in-view is on by default, but controllers run on the task executor's virtual threads, so the request-bound EntityManager is not shared with these transactions.

**Every path that writes `follow`, `follow_request`, `user_block`** (grep over `src/main`; there are no seeds):

| Path | Writes | Can break "no follow or request across a block"? | Plan | Verdict |
|---|---|---|---|---|
| `FollowServiceImpl.followUser`, public | insert `follow` | yes | lock | covered (M1) |
| `followUser` → `FollowRequestService.create` | insert `follow_request`, or `follow` if turned public | yes | lock + `MANDATORY` | covered |
| `FollowRequestService.approve` | insert `follow`, delete request | yes | lock + re-read | covered (M2 better) |
| `FollowRequestService.bulkApprove` (async listener) | `insertIgnoreDuplicate` follows, delete requests | yes | ordered locks + re-read | covered, but I1 |
| `FollowServiceImpl.blockUser` | delete follows and requests, insert `user_block` | yes | lock first | covered |
| `unblockUser` | delete `user_block` | no | none | fine |
| `unfollowUser`, `removeFollower` | delete `follow` | no | none | fine |
| `decline`, `cancel` | delete `follow_request` | no for the block invariant; yes for approve, bulk and cancel consistency | none | **missed** (M2) |
| FK `ON DELETE CASCADE` from `playground_user` | delete all three | no | n/a | no code path deletes users |

**Bulk approve.** The order is deterministic with M3's change. Today there is no limit on the count, which is I1. The deadlock analysis is in I1.

**Better designs, compared honestly.**

| Design | DB-enforced | Cost | Verdict |
|---|---|---|---|
| App advisory lock per pair (plan) | no (every writer must call it) | small; shared lock table bounded per transaction (I1) | **Keep**, with I1, M2, M3; M11 if you want enforcement |
| Lock-row table `user_pair(low_id, high_id)` with `INSERT … ON CONFLICT DO NOTHING; SELECT … FOR UPDATE` | no | a table that grows with every pair ever touched; row locks live in tuples, so no shared-table limit | Reasonable alternative only if I1's chunking were impossible |
| `BEFORE INSERT` triggers on the three tables that take the same advisory lock and check or delete | **yes**, for every writer including future code and fixtures | logic in SQL; refusals surface at flush or commit as integrity errors unless every write uses `saveAndFlush`; `insertIgnoreDuplicate` takes one lock per row (I1 again) | Strongest guarantee, worse error handling; M11 gets most of the benefit in Java |
| One `user_relation` row per unordered pair with direction flags and a `CHECK` (no follow or request flag when a block flag is set) | **yes**, declaratively; the pair row's key serializes writers | rewrites three tables; both follower lists become direction-filtered partial indexes on (low, …) and (high, …) with a `UNION`, and so do counts and keyset | Not worth it: the invariant is simple; the read side would get much worse |
| `SERIALIZABLE` on these transactions | yes (SSI catches the write skew) | every caller needs retry on `40001` | No |

## Item 2: the block set per event

- **SQL:** `select blocked_id from user_block where blocker_id = :u union select blocker_id from user_block where blocked_id = :u`.
- **Plan** (`counterparts.log`):
  - 300 blocks: `Unique → Merge Append (Index Only Scan user_block_blocker_blocked_ux; Sort ← Index Scan user_block_blocked_id_idx)`, 6 buffers, 0.24 ms;
  - none: 4 buffers, 0.08 ms;
  - 5,000: `HashAggregate → Append (Index Only Scan …ux; Bitmap Heap Scan ← Bitmap Index Scan user_block_blocked_id_idx)`, 35 buffers, 2.6 ms;
  - the generic plan has the same shape.

  The plan's "two index scans, sub-millisecond" is true up to a few hundred blocks. M6 makes it index-only and halves the 5,000 case.
- **Connections:** M7. There is no pool deadlock: the publisher holds one connection and needs no other, and subscribers borrow briefly on executor threads. Under fan-out with 10 connections the risk is starvation, and Task 1 adds one checkout per subscriber per event unless the first read is inside an existing transaction. There is no integration-level statement count. If you want one, Hibernate `Statistics` around a two-subscriber event can assert "+1 statement per subscriber".

## Item 3: the follower lists

- **Total order and unique cursor:** yes, `(created_date DESC, id DESC)` with `id` the primary key (I3, ties).
- **Indexes serve both lists and both directions:** yes (measured). `follow_following_id_created_idx` gives an `Index Scan` for followers and `Index Scan Backward` for `last`/`before`; `follow_follower_id_created_idx` does the same for following. There is no `Sort` in any case, against today's top-N heapsort over all 20,200 followers (6.8 ms).
- **Redundancy:** dropping `follow_following_id_idx` is right, because the new index leads with `following_id` and still serves `fk_follow_following`, `countByFollowing_Id` and `countFollowersByFollowingIdIn` (index-only, measured 3.2 ms for 20,500 rows) and `findByFollowing_IdAndFollower_IdIn` (served by the unique index, 4 buffers). `follow_follower_following_ux` must stay for uniqueness. Each new index is 19 MB per 500k rows.
  - Unrelated note: `mutualFollows` and `blockedUsers` sort by `id` alone (`FollowController:121`, `:134`), which no index orders within a follower or blocker. That is pre-existing and not in scope.
- **`NOT IN` semantics:** a null cannot enter the list, because the columns are `NOT NULL` and `Set.copyOf` rejects nulls. Empty: see M8. At 300 and 5,000 ids: see I2. Above 65,535 it fails (I2).
- **`NOT EXISTS`:** better long term (I2).
- **`hasNextPage` on a fully filtered page:** right once the filter is in SQL, because Spring Data fetches `limit + 1` rows after the filter. Measured: a cursor just before the 300 blocked rows returned a full page (`Rows Removed by Filter: 800` = 500 before the cursor + 300 blocked).

## Item 4: `created_date NOT NULL`

See I3. In short: production writers always set it (the field initializer and the native `now()`), one test fixture does not, there are no seeds, and ties are broken by `id`.

## Item 5: the race and query-count tests

- **They force the bad order.** `GameRowLockGate` wraps the first writer in a transaction that stays open until `release`. The first writer's JPA writes are not even flushed before commit (sequence ids, allocation 50), so today the second writer never waits, and `awaitWaiters(1)` times out deterministically (RED). With the lock, the wait is observed through `pg_blocking_pids`, which sees advisory waits, so GREEN does not depend on timing.
- **Exceptions:**
  - M1: mutation 1 is not caught by the integration test while the after-save re-check stays.
  - M4: the `MANDATORY` unit test cannot fail.
  - M5: the repository lock test cannot use the gate from its package.
  - Mutation 4 (bulk without the re-read) is caught, but for a different reason: the stale `deleteAll` throws `StaleStateException`, rolling back R2's follow too, so the assertion on R2 fails. With M2's counted delete, give it its own assertion: R1 has no follow.
- **Query counts:** only `BlockedUserContextTest` (Mockito `times(1)`) checks them, which is deterministic. There is no SQL-level count; optional, see item 2.

## Planner claims checked and found true

- K10: `Follow`, `FollowRequest` and `UserBlock` use `SEQUENCE` with allocation 50, so the insert waits for the flush. The existing re-checks run under READ COMMITTED and cannot see an uncommitted block.
- K11: `approve` saves, deletes, then re-checks, and throws an `AccessDeniedException` whose message names the block. `bulkApprove` has no block check (`FollowRequestService:85-115`, `:143-163`).
- K13: the in-memory filter keeps the unfiltered `hasNext` (`FollowServiceImpl:190-204`).
- K15: V1 line numbers, the nullable `created_date`, and the two existing indexes; no existing index serves `following_id = ? order by created_date desc, id desc` without a Sort (measured: top-N heapsort over 20,200 rows).
- PD2: the counterpart query is served by the two existing indexes and is sub-millisecond at 0–300 blocks (2.6 ms at 5,000).
- PD4: precedent `ResourceMetadataRepository:54` (`select 1 from pg_advisory_xact_lock(hashtextextended(:k, 0))`). Collisions only serialize unrelated pairs, apart from the M3 ordering caveat. A pair lock taken before the dependent reads serializes the five inserting paths (measured with two sessions).
- PD4: "everything else locks one pair, so no lock cycle is possible". True for advisory locks, and I found no cycle through row locks either (I1).
- PD5: `unblockUser` needs no lock, since both outcomes are valid.
- PD7: the entity always sets `created_date`, and the native insert sets `now()`.
- PD7: the two keyset indexes give no Sort in either direction for either list (measured).
- PD7: the seeded EXPLAIN with 300 blocks is under 5 ms (3.8 ms at depth 15,000; but see I5).
- K2: `lock_timeout = '10s'` is set per connection (`application.yaml:12`) and also bounds advisory waits, which matters for I1.
- K6/Task 1: Boot wires the virtual-thread executor into annotated controllers, so batch mappings run off the subscription's emitting thread.

---

# Re-review of revision 2

Scope: `plan-B1a-3.md` revision 2 (629 lines), Tasks 1, 2 and 4 and the decisions they use (PD1–PD7). Read only in the worktree; measured in a second throwaway container, `b1a3-dbreview2` (`postgis/postgis:18-3.6`, PostgreSQL 18.3, defaults), now stopped and removed. It had V1 with revision 2's index changes applied (the keyset follow indexes, `follow.created_date NOT NULL`, `user_block_blocked_blocker_idx`, `follow_request_target_id_id_idx`), the first review's seed, 15,000 pending requests to target 30000 from 15,000 accounts in random id order, about 28,000 requests spread over 2,000 other targets, and one `user_preferences` row per account. Scripts and output: `/tmp/claude-1000/s/469229652006/scratchpad/b1a3-db/r2-*`.

## Verdict per task

| Task | Give to an implementer as written? | What stops it |
|---|---|---|
| **Task 1** (3a-1) | **Yes.** | Nothing blocking. One wording fix to a test (R2-M1). |
| **Task 2** (3a-2) | **Yes, after two changes.** | R2-I1: a bulk approval keeps approving after the owner goes back to private (measured). R2-I2: `visibilityChangeHolds_privateFollowWaits_followsDirectly` cannot observe the wait it asserts, because the gate never sends the `UPDATE`. Also R2-M2 to R2-M4. |
| **Task 4** (3b-1) | **Yes, after one change.** | R2-I3: the count cost claim and the plan-shape test `counterpartFollowCount_planProbesTheUniqueIndex` assert a plan PostgreSQL does not choose (measured, seeded and unanalyzed). Also R2-M5. |

## Status of the first review's findings

| # | Status | Evidence or remark |
|---|---|---|
| I1 bulk lock count | **Resolved** | Chunks of at most 100, one transaction each, locks in one statement ordered by the hash (PD4, PD5). Order and races measured below. New gap R2-I1. |
| I2 `NOT EXISTS` | **Resolved** | PD7: Specification with two correlated `NOT EXISTS`, scrolled by keyset; the viewer id passed, not the set. |
| I3 `NOT NULL` fixture | **Resolved** | Task 4 Step 2 updates `insertFollow`; `createdDate_notNull` inserts an explicit NULL. |
| I4 bitmapscan off | **Resolved** | Global Constraints line 67; backward plan-shape case added. |
| I5 keyset as a filter | **Resolved as recorded** | Stated in PD7 and Task 4 Step 4; queued as its own app-wide PR. |
| M1 after-save re-check | **Resolved** | PD5; mutation 1 now names the integration test. |
| M2 counted claim, lock `decline` and `cancel` | **Resolved** | PD5; all eight orders measured correct (below). |
| M3 hash order, one statement | **Resolved** | Measured below. |
| M4 `MANDATORY` on the repository | **Resolved** | `lockPairs_outsideATransaction_throws`. |
| M5 race test in `integration` | **Resolved** | `pairLock_samePairWaits_otherPairDoesNot` in `FollowBlockRaceIntegrationTest`. |
| M6 index-only counterpart query | **Resolved** | PD2, Task 1 plan-shape test names both index-only scans. |
| M7 lazy, no monitor held while borrowing | **Resolved** | PD1's two conditions, with tests. R2-M1 is wording only. |
| M8 Hibernate version, empty list | **Resolved** | |
| M9 private-to-public race | **Resolved for the race it names** | Both orders measured below. The fix leaves R2-I1 (the reverse switch during a bulk approval) and R2-M3 (`FOR SHARE` in a read-only transaction). |
| M10 invitations and blocks | **Resolved (direction)** | Q-C default, Task 10 under the pair lock and chunked. |
| M11 entity-listener guard | **Not taken; acceptable** | Optional in the first review. The plan's reason holds: every writer in K16 is covered, and each has a race test. |

## Measurements of what is new

### 1. Chunk locks: does PostgreSQL take them in hash order?

Yes. `r2-lockorder-explain.log`, `EXPLAIN (VERBOSE)` of the plan's statement:

```
Aggregate  Output: count(pg_advisory_xact_lock((hashtextextended(x.x, '0'::bigint))))
  ->  Unique
        ->  Sort  Sort Key: (hashtextextended(x.x, '0'::bigint))
              ->  Function Scan on unnest x
```

- The lock call sits in the `Aggregate` above the `Sort`, so it runs on rows already in hash order. A subquery with `DISTINCT` and `ORDER BY` is never pulled up into the outer query.
- **Behavioural check** (`r2-lockorder.log`): a second session held the 50th-smallest of 100 hashes. While the chunk statement waited, it held exactly **49** advisory locks, all below the held key, and 1 was waiting.
- The naive form `select pg_advisory_xact_lock(h) from unnest(…) order by h` behaved the same, because PostgreSQL postpones volatile target-list expressions past the sort. The plan's form does not rely on that.

### 2. Chunk against block, cancel, decline and a single approve, both orders

Measured in `r2-race.log`, emulating each writer's SQL in revision 2's order: lock, then counted delete, then insert. R1's request is in the chunk.

| Order | Outcome | Correct? |
|---|---|---|
| chunk holds; block (T blocks R1) waits | the chunk approves 100 and commits; the block's delete removes R1's follow (`DELETE 1`); end state: no follow, no request, block | yes |
| block holds; chunk waits on R1's key | the chunk claims 99 (`claimed_r1 = f`); end state: no follow, block | yes |
| chunk holds; cancel waits | cancel count 0 → unknown-request answer; R1 follows T | yes (as `bulkHolds_cancelWaits_cancelNotFound_requesterFollows`) |
| cancel holds; chunk waits | the chunk claims 99, no follow for R1 | yes |
| chunk holds; decline waits | decline count 0; R1 follows | yes |
| decline holds; chunk waits | the chunk claims 99, no follow | yes |
| chunk holds; approve waits | approve claims 0, inserts 0 → unknown-request answer; one follow | yes |
| approve holds; chunk waits | the chunk claims 99; approve's single follow stands | yes |

- No errors, no deadlocks, no `StaleStateException` equivalent.
- In every order the waiter's next statement saw the holder's commit.
- A 15,000-request backlog ran as 150 chunk transactions in **0.59 s** inside the database (`r2-flip.log`, a PL/pgSQL procedure that commits per chunk). In the app, add a few round trips per chunk.

### 3. Preferences `FOR SHARE` against the private-to-public `UPDATE`

Measured in `r2-share.log`.
- **The `UPDATE` holds the row first; the follow waits.** The follow's pair lock was granted, then its `FOR SHARE` read waited until the `UPDATE` committed at 34.1033 s and returned **PUBLIC** at 34.1032 s, so it follows directly. Correct.
- **The follow holds `FOR SHARE` (read PRIVATE, inserted a request); the `UPDATE` waits.** The `UPDATE` ran right after the follow committed (36.3516 s → 36.3519 s), and the request was visible, so the bulk approval will see it. Correct.
- **Deadlock probe** (a follow holding the pair lock and `FOR SHARE`; the `UPDATE` waiting on the row; a second follower G taking `FOR SHARE`, then waiting on the same pair lock). No deadlock. G's `FOR SHARE` was granted at once even though the `UPDATE` was queued (row share locks do not queue behind a waiting updater). G then waited for the pair lock, and the `UPDATE` went through after both committed. There is no cycle by construction: every path takes the pair lock before the row; the visibility change takes no pair lock; a bulk chunk never touches the row.
  - Side effect, not a bug: a steady stream of follow attempts can keep the visibility `UPDATE` waiting. `lock_timeout = '10s'` bounds it, and the user's save then fails. Acceptable; noted.

### 4. `follow_request_target_id_idx` → `(target_id, id)`

Measured in `r2-fr.log` and `r2-fr2.log`.
- **Nothing else needs the single-column index.** Every query that filters on `target_id` is served by any index that leads with it: the FK `fk_follow_request_target`, `findByTarget_Id`, the counted claim (`target_id = ? and id = ?` → `Index Cond: ((target_id = 30000) AND (id = 51))`), and the block's pair delete (`BitmapOr` over `…requester_target_ux` and the new index). `findByTarget_IdAndRequester_IdIn` uses `follow_request_requester_target_ux`.
- **The chunk read is served:** `Index Scan using follow_request_target_id_id_idx`, `Index Cond: ((target_id = 30000) AND (id > 400000))`, 0.11 ms.
- **But the incoming-requests list is not served, by the old index or the new one** (R2-M4). `FollowRequestController.followRequests(INCOMING)` sorts by `createdDate desc, id desc` (`FollowRequestController:53-54`). With 15,000 pending it plans a top-N heapsort over all 15,000 rows: 2.7 ms on page 1, growing with the backlog. A single `(target_id, created_date DESC, id DESC)` serves the list (`Index Scan`, 0.04 ms). It also serves the chunk read if the chunk pages by `(created_date, id)` with a row-value cursor in its native SQL: `Index Scan Backward`, `Index Cond: ((target_id = 30000) AND (ROW(created_date, id) > ROW(…)))`, 0.06 ms.

### 5. Counts that leave out people in a block with the viewer

Measured in `r2-counts.log`, `r2-counts2.log` and `r2-counts3.log`. The batch is 20 accounts, account 1 among them (20,500 followers, 20,668 follow rows across the batch).

| Viewer's blocks | Existing total query | Plan's subtraction query | Sum (plan) | One scan: `count(*) - count(*) filter (where follower_id in (counterparts))` | Probe form (`= any(array)` on the unique index) |
|---|---|---|---|---|---|
| 0 | 5.6 ms | **0.12 ms** (empty hash, outer side skipped) | 5.7 ms | 9.8 ms | 3.1 ms |
| 300 | 4.7 ms | 4.7 ms | 9.4 ms | 9.3 ms | 4.0 ms |
| 5,000 | 7.0 ms | 8.4 ms | 15.4 ms | 11.3 ms | 30.7 ms (8,030 buffers) |

- **The plan's cost model is wrong** (R2-I3). PD7 says "one probe of `follow_follower_following_ux` per counterpart per account in the batch: B × N probes … independent of how many followers the account has". PostgreSQL picks a **Hash Semi Join** (300) or **Hash Join** (5,000): it reads every follow row of the batch through `follow_following_id_created_idx` (20,668 rows, 501 buffers) and hashes the counterparts. So the cost scales with the batch's follower total, not with B × N. Forcing probes (last column) is worse at 5,000. On an unanalyzed test table with seqscan and bitmapscan off, the plan is also `Hash Right Semi Join` over `follow_following_id_created_idx` (`r2-tiny-count.log`), never a probe of the unique index. The plan's "0 extra work for a viewer with no blocks" is true.
- **Can count and list disagree?** Not in steady state. The list hides a follower when a block exists in either direction between the viewer and that follower; the subtraction removes follows whose follower is in the viewer's counterpart set, which is the same set. A mutual block cannot double-subtract, because `IN` is a semi-join. Anonymous viewers get totals and an unfiltered list. On your own profile both are 0, since a block already deleted those follows.
  - Transiently they can differ: the total, the subtraction and the list are separate statements, each with its own READ COMMITTED snapshot, so a follow or unfollow committing between them makes the count off by one for that response. The list-against-count part is inherent in any separate count. The total-against-subtraction part disappears if both are one statement (the one-scan column, same cost order). Optional (R2-M5).

## Open findings

### Important

**R2-I1 (Task 2, PD5 bulk approval). The chunk loop keeps approving after the owner switches back to private.**
- Measured in `r2-flip.log`: after chunk 1 committed, the profile was set back to PRIVATE and a new follower's request was inserted (a higher id, as the private path would write). The remaining 149 chunks then approved **everything, including the request sent after the profile went private** (`request sent after going private was approved | t`), with `profile now | PRIVATE`.
- The old single-transaction bulk approval could not do this: it approved only rows it had read before. The chunk loop reads new rows by id as it goes, and with sequence allocation of 50 per JVM, ids do not even order requests by time.
- Concrete failure: an owner with a large backlog goes public, has second thoughts, and goes private within the second or two the loop runs. Strangers who request during that window, and the rest of the old backlog, become followers of a private profile without approval.
- Change:
  - In `approveNextChunk`, **after** the pair locks, read the target's preferences `FOR SHARE` (the same `findForShareByPlaygroundUser_Id`), and return "stop" if they are not PUBLIC. That is the same lock order as `followUser` (pair, then row), so there is no cycle.
  - Add the test `ownerGoesPrivateMidBulk_remainingRequestsStayPending`: a gate holds chunk 2's transaction; the owner's switch back to PRIVATE commits; release; no further follows, and the remaining requests stay pending.
  - Add the mutation "no visibility check in the chunk" → that test fails.

**R2-I2 (Task 2). `visibilityChangeHolds_privateFollowWaits_followsDirectly` cannot see a wait.**
- `UserPreferencesService.updatePreferences` changes a managed entity and calls `save` (`:54-79`). JPA sends the `UPDATE` only at flush, which is the commit of the gate's transaction. While the gate holds, the row is not locked, so `followUser`'s `FOR SHARE` read returns PRIVATE at once: `awaitWaiters(1)` times out, and the test fails against correct code.
- Change: the gate step is `updatePreferences(…)` followed by `entityManager.flush()` (or `userPreferencesRepository.flush()`). The real race window is between flush and commit, so this models production. The mirror test `privateFollowHolds_visibilityChangeWaits_bulkApprovesTheRequest` is fine: the waiter is the `UPDATE` at commit.

**R2-I3 (Task 4, PD7 counts). Correct the cost claim, and change the count's plan-shape test to the plan PostgreSQL actually chooses.**
- Evidence: section 5 (measured hash joins, cost following the batch's follower total).
- Concrete failure: `counterpartFollowCount_planProbesTheUniqueIndex` asserts a probe of `follow_follower_following_ux`. On the test database that query plans `Hash Right Semi Join … Index Scan using follow_following_id_created_idx` (`r2-tiny-count.log`), so the test is RED against correct code, or an implementer bends the query to force probes, which costs 30.7 ms at 5,000 blocks against 8.4 ms.
- Change:
  - PD7 cost text: "reads the batch's follow rows through `follow_following_id_created_idx` and hash-joins the viewer's counterparts. Measured on a 20-account batch holding a 20,500-follower account: about 5–8 ms on top of the total's 5–7 ms, for 300 and 5,000 blocks; 0.1 ms with no blocks."
  - Rename the test to `counterpartFollowCount_indexOnlyCounterparts_keysetIndexForFollows_noSeqScan`, asserting `Index Only Scan using user_block_blocker_blocked_ux`, `Index Only Scan using user_block_blocked_blocker_idx`, `follow_following_id_created_idx`, and no `Seq Scan`. Do the same for the following-side mirror with `follow_follower_id_created_idx`.

### Minor

**R2-M1 (Task 1).** `concurrentFirstUse_noMonitorHeldWhileLoading` says the stub blocks the first load "until the second has entered `getBlockedUserIds`"; a test cannot see method entry. Say "until the second thread has also called `findCounterpartIdsOf`". With the compare-and-set design both threads load; with a `synchronized` load the second never reaches the repository and the latch times out (RED).

**R2-M2 (Task 2).** Bind the key and id lists as arrays. `cast(:keys as text[])` and `id = any(:ids)` need a `String[]` / `Long[]` bound as one SQL array. A `Collection` parameter makes Hibernate expand it to `(?, ?, …)`, which is invalid inside `cast(… as text[])` and `any(…)`. The slice test `lockPairs_takesOneAdvisoryLockPerDistinctHash` catches it; say so in the repository signatures (`String[] keys`, `Long[] ids`).

**R2-M3 (Task 2).** `getByUserIdForShare` must not be `@Transactional(readOnly = true)` like `getByUserId` (`UserPreferencesService:47-52`). Measured: `ERROR: cannot execute SELECT FOR SHARE in a read-only transaction`. Inside `followUser`'s read-write transaction it would only participate, but a read-only outer transaction would fail. Make it `@Transactional(propagation = MANDATORY)` without `readOnly`: the lock means nothing outside the caller's transaction.

**R2-M4 (Task 2, V1).** Use one index `follow_request_target_created_idx (target_id, created_date DESC, id DESC)` instead of `(target_id, id)`. Page the chunk by `(created_date, id)` with a row-value cursor in its native SQL (backward scan, measured 0.06 ms). That also serves the incoming-requests list, which today top-N-sorts the whole backlog (2.7 ms at 15,000). The cursor argument holds unchanged once R2-I1 stops the loop on a switch back to private. If you keep `(target_id, id)`, add `follow_request_incoming_list` to "Found, not fixed".

**R2-M5 (Task 4, optional).** Compute total and hidden in one statement (`count(*) - count(*) filter (where follower_id in (counterparts))`, measured 9–11 ms flat), or keep two statements and use the plain total alone when the viewer's set is empty (the plan's cheap path: 0.1 ms extra). Either is fine. The one-statement form removes the total-versus-subtraction skew, not the count-versus-list one.

## Revision 2 claims checked and found true

- PD4: one statement ordered by the hash takes the locks in that order (EXPLAIN VERBOSE and the 49-of-100 check).
- PD5: lock, then counted claim, gives the right answer in all eight chunk orders and without errors. A request that cannot be approved is skipped and the loop still ends. 150 chunks for 15,000 requests stay far below the lock-table limit (100 locks per transaction against about 14,000).
- PD5: `FOR SHARE` closes K11 in both orders, and there is no deadlock with the pair lock.
- Task 2 Step 4: `(target_id, id)` serves `findChunkAfter` with no Sort, and still serves the FK and `findByTarget_Id`.
- PD7: a viewer with no blocks pays almost nothing for the per-viewer count (0.12 ms).
- PD7: counts and lists exclude the same people.
- Modulith 2.0.3's `@ApplicationModuleListener` has a `propagation` attribute (bytecode).
