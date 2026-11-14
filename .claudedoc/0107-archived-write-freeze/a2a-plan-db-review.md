# A2a plan — database review (persistence, locking, concurrency)

Reviewer seat: `database-reviewer` (PostgreSQL 18, Hibernate 7, Spring `@Transactional`, READ COMMITTED, Hikari pool 10, `lock_timeout` 10 s). Skills loaded: `jpa-patterns`, `postgres-patterns`.
Plan: `plan-A2a.md`. Code: backend worktree at `76392551`. Every claim below was checked against the code, not the plan's F-table.

## Summary

The core mechanism holds. On every gated path the archived decision comes from the scalar result of the locking `select … for share`, never from a cached entity. Every gated path takes the owner lock before its first write. The archive takes its exclusive lock before touching any child row. I found no deadlock cycle between joins and archive.

Three things are wrong, and none of them breaks correctness:
- One stated guarantee is false. PostgreSQL share lockers do not queue behind a waiting updater (interleaving 4).
- Three A1 race tests will pass for the wrong reason once `saveAndFlush` lands.
- Task 6 leaves sendInvitations and the redeem lock order unpinned. Its "fails on main" reasoning is also wrong for three of its tests.

No Critical findings.

## What I verified (no change needed)

- **The archived check reads the locked row.** Each gated path loads the owner entity before the gate: `requireLeague`/`requireGroup` in `createOrReactivate` (`LeagueMembershipServiceImpl.java:95`, `GroupMembershipServiceImpl.java:78`), `ownerReadGate`/`ownerAttributes` in send and create, and `requireById` in org. The plan's gate does not read that entity. It returns `Optional<Boolean>` from `select status = 'ARCHIVED' … for share` (Task 2, plan l.244-246). A waiting `FOR SHARE` under READ COMMITTED runs EvalPlanQual after the archive commits. It locks the newest row version and evaluates its select list on that version, so the gate sees `ARCHIVED`. Correct.
- **No lock upgrade.** The query is native and scalar, so there is no Hibernate lock upgrade on the managed versioned entity. This matches the `GameSeriesRepository.java:40-46` idiom.
- **The lock strength is right.** `FOR SHARE` conflicts with the archive's versioned `UPDATE`, which is `FOR NO KEY UPDATE`: `status` and `archived_at` are not in any unique index (V1 `league_status_idx` and `organization_active_idx` are non-unique partial indexes). `FOR KEY SHARE` would not block the archive, so it would be wrong. `FOR SHARE` does not conflict with FK checks.
- **No join path writes before its gate.** Send, create, resend, accept, redeem, the two `createOrReactivate`, and org add all write nothing before the gate. Invitation, InviteLink, LeagueMembership and GroupMembership ids are `SEQUENCE` with allocation size 50 (`Invitation.java:21-22` and the others). Their inserts are deferred to flush, so even `save()` calls emit no SQL before commit or auto-flush. Redeem's `decrementUsesRemaining` runs immediately (`InviteLinkServiceImpl.java:196`). The plan puts it after the gate, which is correct.
- **No join writes the owner row.** I checked every `league.set*`, `group.set*` and `organization.set*`. None runs on a join path, and logos live in `resource_metadata`, not the owner row. So there is no share-to-exclusive upgrade.
- **Nothing slow runs after the gate.** Cerbos runs before it on every path. After it come only DB work, the in-memory Bucket4j limiter (`LeagueRateLimiter`), `PlaygroundUserServiceImpl.getUser` (a repository `findById`), and `principal.attributes().clear()`. Every listener is `@ApplicationModuleListener`, which runs after commit and asynchronously (`LeagueChatRoomSyncListener.java:55-110`, `LeagueNotificationFanoutListener.java:60-125`). The only in-transaction side effect is the Modulith JPA `event_publication` insert, which has no FK to the owner tables.
- **No `@Version` on invitations or links.** `Invitation`, `InviteLink` and `AbstractAuditingEntity` have no `@Version`, so bulk updates on them are safe.
- **The bulk updates re-check correctly.** An `UPDATE` that waited on a row lock re-evaluates its WHERE on the new version under READ COMMITTED. A row that was just declined, revoked or swept no longer matches `status = SENT` or `revoked_at IS NULL` and is skipped. Gated joins can never hold an invitation or link row lock while the archive waits on it: a join takes child-row locks only after its owner share lock, and the archive's bulk updates run only after its exclusive lock.
- **Indexes cover the bulk updates.** `invitation_owner_status_idx (owner_type, owner_id, status, id)` covers the invitation revoke with three equality columns. `invite_link_owner_idx (owner_type, owner_id, id)` covers the link revoke with a residual filter (V1 l.1621-1643). The gate uses the primary key.
- **Owners are never deleted.** No path deletes a league, group or organization, so there is no FK or ON DELETE interaction.
- **No catch fires in the archive methods.** None of them has an in-method stale-write catch: only the update methods do (`LeagueServiceImpl.java:202-206` and the equivalents). With `saveAndFlush`, `ObjectOptimisticLockingFailureException` comes out of the service unchanged. The wire answer is still the top-level `INTERNAL_ERROR`, the same as today.
- **The deadlock test works for accept.** `acceptInFlight_archiveWaits_…` would catch the wrong archive order ("revokes first, owner flushed at commit"). The holder's invitation `UPDATE` is deferred to its commit, so the waiting archive's bulk revoke gets row X first. Then the holder's commit waits on X while the archive waits on the owner: a deadlock, surfaced by `release()` → `holder.get()` or by the waiter's error.
- **Pool pressure is acceptable.** A join holds the share lock for milliseconds. A 200-recipient send runs about 400 statements. The archive holds its exclusive lock for milliseconds plus any wait on child rows held by ungated writers (decline, revoke, sweep, series writers), all short. Joins blocked behind an archive each pin one connection, bounded by `lock_timeout` 10 s. Blocked transactions already hold their connections, so the pool cannot deadlock.

## Critical

None.

## Important

### DB-I1 — Interleaving 4 is false: PostgreSQL share lockers bypass a queued updater, so a stream of joins can starve an archive

- **Plan:** D4 l.68 ("it queues behind A's tuple lock, then refuses (A is not starved)"). The same assumption is in "Pinned by Task 6".
- **Evidence (PostgreSQL `heap_lock_tuple`):** a `LockTupleShare` request skips sleeping when the tuple's xmax is lock-only and not exclusively locked (`HEAP_XMAX_IS_LOCKED_ONLY && !HEAP_XMAX_IS_EXCL_LOCKED` → `require_sleep = false`). The heavyweight tuple lock that orders waiters is taken only on the sleep path. A waiting `UPDATE` sets nothing on the tuple; it sleeps in `MultiXactIdWait` holding only the tuple lock. So a new `FOR SHARE` on a row that only J1 share-locks gets the lock at once, even while A is queued.
- **Interleaving:**
  1. J1 takes `FOR SHARE` on league 10.
  2. A's `saveAndFlush` blocks on J1.
  3. J2 runs `FOR SHARE`, does not wait, reads ACTIVE, and joins.
  4. J1 commits; A keeps waiting on J2.
  5. J3 arrives before J2 commits, and so on.

  A gets the lock only when the overlap breaks. Otherwise it fails at 10 s with `PessimisticLockingFailureException`, a top-level error.
- **Correctness is unaffected.** Every bypassing join commits while the owner is ACTIVE, and A revokes its leftovers afterwards. What is wrong is the fairness claim, and a Task 6 author who writes "J2 waits, then gets archived" will get a test that fails.
- **Cost:** a continuous overlap for 10 s needs sustained parallel joins on one owner, which is unrealistic here. MultiXact overhead is negligible: at most about 10 members (the pool size). Each `FOR SHARE` writes a lock-only xmax plus a WAL record and clears the page's all-frozen bit, which is noise at this scale.
- **Change:** rewrite interleaving 4:

  > "A join that arrives while A waits gets the share lock immediately (PostgreSQL lets share lockers pass a queued updater), reads ACTIVE and commits before A; A then revokes what it created. Unfair, not unsafe: overlapping joins sustained past `lock_timeout` fail the archive with a top-level `PessimisticLockingFailureException`."

  Add that to "Residuals (accepted)". Optional guard in Task 6: `joinArrivesWhileArchiveQueued_joinsWithoutWaiting_archiveThenRevokes`. Construction: hold J1, queue the archive (`awaitWaiters(1)`), run J2 to completion before `release()`, then release and assert J2's membership is active and its link or invitation is revoked by the archive.

### DB-I2 — `saveAndFlush` makes A1's three `staleArchive_*` tests pass for the wrong reason; the plan treats them as an unchanged stop gate

- **Plan:** D1 l.37 ("Task 1 re-runs `ArchiveUpdateRaceIntegrationTest` as a stop gate"), Task 1 Step 4 l.233-234.
- **Evidence:**
  - `ArchiveUpdateRaceIntegrationTest.java:176-250`: inside `outerTx`, the tests call `archiveX(…)`, then assert `isSameAs(primed)`, the status and, for groups, `series ENDED`. The exception is expected at commit.
  - `:113-114` says "The conflict surfaces at commit because the services do not flush."
  - `:198` says the cascade "rolls back with it".
- **What happens with `saveAndFlush`:** the versioned `UPDATE … WHERE version = v0` matches 0 rows inside the service call. The repository proxy translates `StaleObjectStateException` into `ObjectOptimisticLockingFailureException`, whose `persistentClassName` is the entity name. It propagates through the lambda, and `outerTx` rolls back and rethrows. `assertThatThrownBy(...).isInstanceOfSatisfying(...)` still passes, so the stop gate never trips. But:
  - all in-lambda assertions become unreachable;
  - the group test's cascade never runs, so "rolls back with it" is no longer tested;
  - the class Javadoc (l.40-46) and the l.113 comment become false.

  That is exactly the ledger condition A1 recorded.
- **Change** (Task 1 Files += `ArchiveUpdateRaceIntegrationTest.java`):
  - In the three `staleArchive_*` tests, wrap the archive call itself inside the outer lambda: `assertThatThrownBy(() -> service.archiveX(id, adminPrincipal())).isInstanceOfSatisfying(ObjectOptimisticLockingFailureException.class, e -> …persistentClassName…)`.
  - Then let the outer transaction roll back. It is already rollback-only, so expect `UnexpectedRollbackException` or wrap in `assertThatThrownBy`.
  - Delete the unreachable assertions, or move the group's series assertion to the post-rollback DB check (it already exists at l.226).
  - Update l.40-46 and l.113-114: archives flush, and updates still fail at commit.
  - For the group test, seed one SENT invitation and one active link, and assert that both are unchanged after the failed archive. This pins that a losing archive revokes nothing.
  - Add to Global Constraints: "No `catch` around `saveAndFlush` in the archive methods" (a catch would change the exception type and silently re-break these tests).

### DB-I3 — Task 6 does not pin sendInvitations or the redeem lock order, and `awaitWaiters` cannot tell where a waiter is blocked

- **Plan:** Task 6 table l.414-425, Step 2 l.428-429, D4 l.69 ("Task 6 pins this").
- **Evidence and interleavings:**
  1. **sendInvitations is not raced in either order.** This is the one creation path with deferred inserts plus a prior-row auto-revoke (`InvitationServiceImpl.java:189-211`) and the partial unique index `invitation_pending_user_uidx`. D4 case 1 says the archive revokes what J created, because A's bulk `UPDATE` takes its snapshot after J's commit. That is pinned for links (`createInviteLinkInFlight_…`) but not for invitations. The stop gate even names "a new SENT row", yet no test can produce one.
  2. **The redeem deadlock in D4 cannot be produced by `holding()`.** The wrong order is decrement (locks link L) → gate. It needs J to stop between the decrement and the gate, while the archive takes the owner lock and then reaches L. `holding()` runs the holder's whole service call before anything is queued. If the implementer puts the gate after the decrement:
     - `redeemInFlight_archiveWaits_…` still passes (J holds L, then the share lock; A waits; no cycle);
     - `archiveInFlight_redeemCapped_…` fails only on the answer type (`InviteLinkExhaustedError`), not as a deadlock.

     So the claim "Task 6 pins D4's lock order" is true for accept only. The unit test `archiveRevokedLink_throwsGroupArchived_beforeDecrement` covers only the archived branch.
  3. **The claim about `main` is wrong for three tests.** The plan says "on main every `archiveInFlight_*` would time out at `awaitWaiters(1)`, because the join never queues". On `main`:
     - Accept blocks at commit on invitation X, which the holder archive's bulk revoke row-locks.
     - Resend blocks on X the same way.
     - The capped redeem's decrement blocks on L.

     So `awaitWaiters(1)` passes on `main`, and the test fails later on the answer. The answer assertions still catch the bug, but `awaitWaiters` does not prove the waiter is at the gate. A misplaced gate that blocks on a child row reads the same.
  4. **Missing J-first orders:** `addLeagueMember` (only A-first) and `sendInvitations`.
- **Change:**
  - **Add Task 6 rows:**
    - `archiveInFlight_sendInvitations_waitsThenGetsLeagueArchived_noNewSentRow`;
    - `sendInvitationsInFlight_archiveWaits_thenRevokesTheNewInvitations`: holder sends 2 invitations, one replacing a prior SENT; after release, the new rows are `REVOKED`, the prior is `REVOKED`, and there is no unique violation;
    - `addMemberInFlight_archiveWaits_memberStaysActive`.
  - **Add success-path `InOrder` unit tests:**
    - Redeem: `gate.requireNotArchived` → `decrementUsesRemaining` → `inviteLinkRedemptionRepository.save`, capped and active.
    - Send: gate → `findByOwnerTypeAndOwnerId…AndStatus` → `invitationRepository.save`.
    - `createOrReactivate`: gate → `findBy…DepartedAtIsNull` → `membershipRepository.save`.
    - Resend: gate → `save`.

    Replace "Task 6 pins this" (l.69) with "Task 6 pins accept; the unit `InOrder` tests pin gate-before-first-write for the rest".
  - **Add a wait-site check to `GameRowLockGate`:** `awaitWaiterOn(String sqlFragment)`, the same recursive chain filtered on `pg_stat_activity.query ilike '%' || ? || '%'` and `wait_event_type = 'Lock'`. Join waiters use `'for share'`. Archive waiters use `'update league'` or `'update casual_group'`.
  - **Correct Step 2's `main` sentence** to "on `main` the waiter either does not block (adds, create) or blocks on the child row the archive revoked (accept, resend, capped redeem) and then answers a success or a non-archived type".

## Minor

### DB-M1 — archiveGroup's real lock order differs from D4's text, and an old series-order hazard sits under a longer transaction

- **Plan:** D4 l.69 ("Archive: owner → (game_series) → invitation → invite_link"), D1 l.37.
- **Evidence:** `GroupServiceImpl.java:193-197` loads the series without a lock or an `ORDER BY` and calls `saveAll`, which leaves dirty versioned entities. The plan's JPQL bulk updates auto-flush only the actions whose query spaces overlap (`invitation`, `invite_link`). Hibernate's AUTO flush is all-or-nothing on overlap, and the series actions do not overlap, so the `game_series` UPDATEs run at commit, last. The real order is: group → invitation → invite_link → game_series (commit), in persistence-context order. Departure cleanup locks the same series in id order (`OccurrenceRsvpServiceImpl.java:262` → `findByGroupIdAndStatusOrderByIdAsc`).
- **Interleaving:** this predates A2a. With two series S1 < S2: archive updates S2 first, departure holds S1 and waits on S2, archive waits on S1. PostgreSQL detects the deadlock and aborts one side. A2a adds no cycle, because departure takes no owner lock, but the archive now holds more locks (invitation and link rows) while exposed.
- **Change:** fix the D4 text to the real order. Add to Later: "archiveGroup's cascade should update series in id order (or lock them with `findByGroupIdAndStatusOrderByIdAsc` before `saveAndFlush`)". That is not for A2a, because it would be a new lock.

### DB-M2 — Capture `now` after `saveAndFlush`, not before it

- **Plan:** Task 1 Interfaces l.207 ("with one `Instant now`").
- **Interleaving:** A takes `now` and then waits up to 10 s behind joins. Invitations that expire during that wait still match `expires_at > :now` and are marked `REVOKED` instead of reading `EXPIRED`. The overlap with the hourly sweep (`InvitationRepository.java:59-63`, `expires_at < :now_sweep`) is then up to 10 s of rows wide. Two bulk UPDATEs that lock overlapping rows in different index orders (owner index vs `invitation_expiry_sweep_idx`) can deadlock, which is unlikely but possible.
- **Change:** in both archives, take `Instant now = Instant.now()` right after `saveAndFlush` returns. Use it for `lastEventAt`, `revokedAt` and `lastModifiedDate`.

### DB-M3 — State `clearAutomatically = false` explicitly on both revokes

- **Plan:** Task 1 l.205-206; D1 l.39 ("the persistence context cannot go stale").
- **Evidence:** in archiveGroup, the series `ENDED` updates are still pending when the revokes run (DB-M1). The reflex `@Modifying(clearAutomatically = true)` would call `em.clear()` and silently discard them, leaving the series ACTIVE. `GameSeriesIntegrationTest` (l.527) would catch it, but only in the full run.
- **Change:** in the Task 1 interface, write `@Modifying(flushAutomatically = false, clearAutomatically = false)`, or plain `@Modifying` with a Javadoc line: "never clear: archiveGroup's series cascade is still pending". Also note that `spring.jpa.open-in-view` is not disabled (`application.yaml`). If a request-scoped EntityManager spans several mutations in one document, an Invitation or InviteLink managed earlier in that request reads stale after the revoke. This is cosmetic; record it in O-A2a.

### DB-M4 — Make the three lock queries `@Transactional(propagation = MANDATORY)`

- **Plan:** Task 2 l.244-246.
- **Evidence:** the precedent is `ResourceMetadataRepository.java:57-58` (`lockOwnerSlot`). Declared Spring Data query methods default to the repository's `readOnly = true`. Called with no outer transaction, `FOR SHARE` would fail with "cannot execute SELECT FOR SHARE in a read-only transaction". It would never silently release, but MANDATORY states the contract and fails with a clear message. `resolveInvite` is `readOnly` (`InvitationServiceImpl.java:373`), so the gate must never be reachable from it. D3 already uses the entity there.
- **Change:** add the annotation, add a Javadoc line, and add one `OwnerJoinGateTest` case or a grep in Task 7.

### DB-M5 — "Joins never block each other" is overstated

- **Plan:** Architecture l.9, D4 l.63.
- **Evidence:**
  - Capped-link redeems serialize on the link row (`decrementUsesRemaining`, `InviteLinkRepository.java:54-61`).
  - Two sends to the same recipient serialize on the prior SENT row and `invitation_pending_user_uidx`.
  - Concurrent joins of the same user collide on the membership's active-row uniqueness.

  The owner share lock adds no blocking between joins, which is what `joinInFlight_secondJoinDoesNotWait` actually tests, and it correctly uses an unlimited link.
- **Change:** reword to "the owner lock never makes joins wait for each other".

### DB-M6 — Make `GameRowLockGate.holding` fail fast and never leak an open holder

- **Plan:** Task 6 Files l.409.
- **Evidence:** `GameRowLockGate.java:98-113`. If the holder's service call throws (for example, a fixture mistake makes the holder itself refused), `locked` never counts down. `hold()` then waits 5 s and reports "row lock was not acquired", which hides the real exception in the Future. Also, `released.await()` (l.105) has no timeout. A test that does not close the gate leaves an open transaction, and the `@AfterEach` truncation then waits up to `lock_timeout` and cascades failures into later tests.
- **Change:** in `holding`, poll `holder.isDone()` while awaiting `locked`, and rethrow the holder's exception. Require every Task 6 test to use try-with-resources on the gate, as `LogoIntegrationTest.java:426` does.

### DB-M7 — The archive marker depends on user rows never being deleted

- **Plan:** D1 l.40.
- **Evidence:** V1 `revoked_by_id BIGINT REFERENCES playground_user(id)` uses the default `NO ACTION`. No CHECK ties `revoked_at` to `revoked_by_id`. No user hard-delete exists today. If a future account-deletion feature makes this FK `ON DELETE SET NULL`, every admin-revoked link would turn into "revoked by archive", and holders would get the archived answer.
- **Change:** add a Later line: "user deletion must not null `invite_link.revoked_by_id`; add `revoked_reason` first (O-A2a-2)".

### DB-M8 — `createLeague` under an archived organization is still an unlocked check

- **Plan:** D5 l.74 and Goal l.5 ("Nobody joins an archived … Organization").
- **Evidence:** `LeagueServiceImpl.java:116-118` reads `organization.getArchivedAt()` from an unlocked entity. The league insert takes only `FOR KEY SHARE` on the organization through its FK, which is compatible with the archive's `FOR NO KEY UPDATE`.
- **Interleaving:** C reads `archivedAt = null` → archiveOrganization commits → C inserts the league → the archived org has a new ACTIVE league.
- **Change:** this is out of scope for "joins". List it in Accepted residuals or Later ("gate createLeague with the org `FOR SHARE`") so the PR does not imply the org is sealed.

## Verdict

**Approve with changes.** The locking design is sound: the decision is read under the lock, the owner row is locked first on every path, and no cycle exists. Before implementation:
- correct D4's fairness claim and record the starvation residual (DB-I1);
- rewrite the three `staleArchive_*` tests in Task 1 instead of treating them as an unchanged stop gate (DB-I2);
- close Task 6's sendInvitations and J-first gaps, pin gate-before-first-write with unit `InOrder` tests, and add a wait-site check (DB-I3).

The Minor items are wording, small hardening and Later entries.
