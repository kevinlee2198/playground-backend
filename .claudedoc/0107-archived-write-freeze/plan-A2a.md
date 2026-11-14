# 0107 Backend A2a + Client W-A2a: Archived Join Paths Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Nobody can join an archived League, Group or Organization.
- Archiving a League or Group revokes its pending invitations and active invite links in the same transaction.
- Every add path refuses an archived owner: direct and admin adds, invitation send and resend, link creation, accept, redeem, and `createLeague` under an archived org.
- The archived answer goes only to a caller whose call would succeed on an active owner. PO-A2a-7 and PO-A2a-10 are the named exceptions.
- `resolveInvite` and the invitee's `Invitation` say that the owner is archived.
- W-A2a syncs the schema.

**Architecture:**
- Archive locks its own row first (`saveAndFlush`), then runs two bulk revokes (D1).
- Every write that adds a member, or a way in, calls `OwnerJoinGate` after authorization and before its first statement. The gate share-locks the owner row (`FOR SHARE`) and refuses an archived owner (D4). The owner lock never makes joins wait for each other.
- Admin paths answer with the aggregate's `*ArchivedError`. Recipients and link holders get a new `InvitationOwnerArchivedError`, which carries no owner id (D2).

**Tech Stack:** Java 25, Spring Boot 4.1.1, Spring GraphQL, Spring Modulith 2.0.3, Spring Data JPA / Hibernate 7, PostgreSQL 18, Cerbos 0.50, JUnit 5 + Mockito + AssertJ. Client: Next.js 16, Vitest, Playwright.

**Spec and sources:**
- `a2-product-recommendations.md`, decisions 1, 2, 3 (the "no adding" half) and 7.
- Origin: plan-A1 F4, D1, D2, D4, its "Later → A2" item, and DS-M9. C1–C12 are in `.claudedoc/0104-api-client-alignment/design.md` §2.
- Folded reviews: `a2a-plan-design-review.md` (DS-*) and `a2a-plan-db-review.md` (DB-*); see Rulings.
- Line numbers: backend `76392551`, client `0fb6f35`. If a range has moved, locate the code by name.

**Path prefixes:** `J:` = `src/main/java/com/wilton/playground/`, `T:` = `src/test/java/com/wilton/playground/`, `G:` = `src/main/resources/graphql/`, `P:` = `cerbos/policies/`, `V1:` = `src/main/resources/db/migration/V1__initial_schema.sql`, `W:` = client repo root.

## Global Constraints

- **Branches.** Backend: worktree `/home/kevinlee/workspace/playground/playground-backend-a2`, branch `0107-archived-write-freeze/a2-join-paths` from `main` @ `76392551`. Client: `0107-archived-write-freeze/w-a2a` from `main` @ `0fb6f35`.
- **Implementer rules.** `.superpowers/sdd/plan-A2/implementer-rules-a2.md` binds every backend task. Logs go under `.superpowers/sdd/plan-A2/`.
- **TDD.** Write the failing test first and watch it fail; the report states the RED result. A test that passes on `main` is a *guard*, and its run is recorded.
- **Editing.** Use Edit/Write for backend source; no `sed -i`, heredocs, scripts or redirection into source. Never `git stash`.
- **Logging.** Never log or echo tokens, MACs, keys, URLs, filenames or header values. An invite token never appears in a log, an exception message or an error. The archived answer is not logged. Denials stay logged where `assertAllowed`/`requireReadable` decide them.
- **No migration and no Cerbos edit (D7).** `git diff main -- cerbos/policies src/main/resources/db` stays empty, and the PR says **"No DB change"**.
- **Module edges unchanged.** All main changes are in `league` and `G:`; `J:league/package-info.java` is untouched.
- **Locks.** The only new locks are three scalar `… for share` queries, each `@Transactional(propagation = MANDATORY)`, used by `OwnerJoinGate`, `addOrganizationAdmin` and `createLeague`. No new `@Lock`, `FOR UPDATE` or `isolation =`. The only new bulk writes are the two archive revokes. **No `catch` around `saveAndFlush` in the archive methods** (DB-I2).
- **Git.** Stage explicit paths; never `.claudedoc/`. One commit per task: `git commit -m "<subject>" -m "Co-Authored-By: Claude Fable 5.2 <noreply@anthropic.com>"`. PR bodies never link `.claudedoc` and end with `🤖 Generated with [Claude Code](https://claude.com/claude-code)`. "Deployed" means merged to `main` and pulled.
- **Backend `CLAUDE.md`.** `@Autowired` constructors; no wildcard imports or inline FQNs. Unit tests use `MockitoAnnotations.openMocks(this)`, `@Nested` and AssertJ. Controller tests extend `AbstractGraphQlTest`. Integration tests extend `AbstractIntegrationTest` with real Cerbos.
- **Client.** Vitest and the existing helpers only. Queries are json-to-graphql-query objects. Copy goes in `messages/en.json`. Capture test output to a file. Run bare `npx playwright test` once before ready.
- **Merge order: not lockstep.** A2a merges, `../playground-backend` is pulled to `main`, then W-A2a runs.

## Decisions

**D1: Archive revokes pending invitations and active links in its own transaction, with two bulk updates after locking the owner row (PO-A2a-1).**
- **Where.** In `archiveLeague` and `archiveGroup`, after the idempotency return, not in a listener. The admin's list must read "revoked" when the archive returns. D4 needs the revokes under the owner lock that joins take. A listener runs after commit, asynchronously, and can fail on its own. `archiveGroup`'s series cascade is already in the same transaction (F9).
- **Order.** (1) `repository.saveAndFlush(owner)` takes the row lock and runs the version check. (2) `Instant now = Instant.now()`, taken after any lock wait (DB-M2). (3) The group's series cascade (unchanged). (4) `revokePendingForOwner`. (5) `revokeActiveForOwner`. `archiveOrganization` also moves to `saveAndFlush`, so every archive locks its owner first. A1 D4 still holds: writes are still versioned entity writes.
- **A losing archive now fails inside `saveAndFlush` (DB-I2).** The repository proxy turns the 0-row versioned UPDATE into `ObjectOptimisticLockingFailureException`, whose `persistentClassName` is the entity class. Only the update methods have a stale-write catch, so the exception leaves the archive service unchanged and the transaction rolls back, cascade included. The archive controllers catch only NotFound and AccessDenied, the unions have no `StaleWriteError`, and `GraphQLExceptionAdvice` has no handler. The wire answer stays a top-level `INTERNAL_ERROR` (A1 O-A1-1, now O-A2a-4). Task 1 rewrites A1's three `staleArchive_*` tests for this failure point.
- **What is revoked.** Invitations with `status = SENT AND expires_at > now` → `REVOKED`, `lastEventAt = now`. Overdue rows are left for the sweep (→ `EXPIRED`). Links with `revoked_at IS NULL` that are still redeemable → `revokedAt = now`, with `revokedById` **left null**. Both statements set `lastModifiedDate`/`lastModifiedBy`, because bulk updates bypass auditing (F6).
- **Why bulk.** Neither entity has `@Version` (F4). U4 and A1 avoided `@Modifying` only on versioned aggregates, and `expireOverdue` is the precedent. Neither archive loads an invitation or link. Use plain `@Modifying`: `clearAutomatically` would discard `archiveGroup`'s pending series updates (DB-M3).
- **Archive marker.** A link with `revokedAt != null && revokedById == null` was revoked by an archive. The only other writer, `revokeInviteLink`, always sets both fields (F5). **Invariant (DS-M3):** the FK `revoked_by_id → playground_user` is `NO ACTION`, and no user is ever deleted (F12). This goes in the `InviteLink.revokedById` Javadoc; account deletion must revisit it (Later). Invitations have no marker (O-A2a-2).
- **Idempotency.** A repeat archive returns before the revokes. No new event; inviters are not told (PO-A2a-5).
- **Cost if wrong:** two repository methods and three `saveAndFlush` calls to revert.

**D2: Who gets the archived answer, and which error.**
- **Principle.** Archiving never reveals more than the active owner would. The archived answer goes to a caller whose call would succeed on an active owner. Everyone else keeps today's answer in today's C2 order. An archive revoke counts as "not revoked" here. Exceptions: PO-A2a-7 (recipient of an admin-revoked, unexpired invitation: one bit, 7-day TTL) and PO-A2a-10 (a former member re-redeeming).
- **Admin paths:** send, create, resend, `addLeagueMember`, `addGroupMember`, `addOrganizationAdmin`, `createLeague`. Order: read → role → **gate** → invitation state, validation, rate limit, writes (A1 D2). Empty input is refused too (A1 D3). Resend's gate precedes `requireSentAndUnexpired` (DS-I3), so `SENT` rows on owners archived before A2a get the archived answer, not a false `REVOKED`. Answer: `League/Group/OrganizationArchivedError(e.getMessage(), <input id>)` (A1 DS-M4). Resend's input is an invitation id, so it echoes the owner id from the exception (`LeagueArchivedException.getLeagueId()`, added; `GroupArchivedException.getGroupId()`). Its caller passed the owner-admin check, as `InsufficientLeagueRoleError` assumes.
- **Recipient and holder paths** (`acceptInvitation`, `redeemInviteLink`): `InvitationOwnerArchivedError{message, ownerType}`. Fixed copy, no owner id: an UNLISTED league's invitee must not learn its id (`InvitationServiceImpl.java:504-508`), and a link holder may be anyone. Copy (PM §1): `"This league is archived and isn't accepting new members."` / `"This group is archived and isn't accepting new members."`
- **Accept.** (1) Resolve (id: `read`; token: `findByToken`). (2) Recipient check. Anyone else gets `InvitationRecipientMismatchError`, whatever the state. (3) **Gate**, if `status ∈ {SENT, REVOKED}` and unexpired. (4) `requireSentAndUnexpired`. (5) Writes. `createOrReactivate` gates again.
- **Redeem.** (1) `findByToken`. (2) **Admin-revoked** (`revokedById != null`) → `InviteLinkRevokedError`. (3) Expired. (4) **Already redeemed.** A current member gets `alreadyMember: true` (unchanged). A former member goes to the **gate**: archived answer on an archived owner, today's answer on an active one (PO-A2a-10). (5) Exhausted. (6) Cerbos `redeem`. (7) **Gate.** (8) Defensive: `revokedAt != null` → `InviteLinkRevokedError`. (9) Decrement → redemption → membership. The gate precedes the decrement so the owner lock comes before the link row lock (D4). A refusal rolls back either way, so unit `InOrder` tests pin this order, not row counts (DS-M2).
- **Unchanged shrink paths:** `declineInvitation` (`AlreadyResponded{REVOKED}`, PO-A2a-8), `revokeInvitation`, `revokeInviteLink` (idempotent, `revokedBy` null).
- **Exceptions.** The gate throws the existing `League/GroupArchivedException(Long)`. Admin controllers map them to the aggregate errors. Accept and redeem map them to `InvitationOwnerArchivedError.forOwner(LEAGUE|GROUP)`.
- **Cost if wrong:** swap a union member and its catches.

**D3: `resolveInvite` flags an archived owner instead of returning null (PO-A2a-2).**
- **Links.** `findByToken` → null if admin-revoked, expired or exhausted → load the owner (null if missing) → if archived, return a preview with `ownerArchived = true` and `status = REVOKED` → defensive: `revokedAt != null` → null → otherwise today's preview with `ownerArchived = false`.
- **Invitation tokens.** A `SENT`, unexpired token on an archived owner is flagged (owners archived before A2a). A `REVOKED` token stays null, because there is no marker (O-A2a-2). These tokens are never delivered today (F15); the in-app path is D9.
- **Reconciling the SDL.** The doc promises null for an archived owner (`invitation.graphqls:570-571`), but the code never reads status (F3). The PM wants "archived" with no Join button, and a valid link's holder already sees the name and the admins. So a valid link says "archived", and a dead one still returns null. `status = REVOKED` keeps a client that gates Join on `SENT` correct.
- **Cost if wrong:** drop the field and return null.

**D4: Joins share-lock the owner row; archive takes its exclusive row lock first.**
- **Why `@Version` cannot see this race.** A join writes membership, redemption, invitation and link rows, never the owner row. A membership insert takes only `FOR KEY SHARE` on the owner (FK), which does not conflict with the archive's `FOR NO KEY UPDATE` (`GameRepository.java:22-25`). So A1's "checked, not locked" leaves the window open.
- **Mechanism.** The query is `select status = 'ARCHIVED' from league|casual_group where id = :id for share`; for an org, `select archived_at is not null from organization …`. Native and scalar, so no managed versioned entity gets a lock upgrade, which would be version-checked and fail instead of waiting (`GameSeriesRepository.java:40-46`). A waiting `FOR SHARE` reads the newest row version, so the decision comes from the locked row. The lock is held until commit. It conflicts with the archive's UPDATE but not with other share lockers or FK checks. `MANDATORY` makes a call outside a transaction fail loudly; read-only `resolveInvite` never calls it (DB-M4).
- **Callers.** Both `createOrReactivate` (the chokepoint, F8); send, create and resend; accept and redeem early (precedence and lock order); `addOrganizationAdmin` and `createLeague` (the org query). Re-locking in the same transaction is a no-op.
- **Interleavings** (J = join or creation, A = archive; READ COMMITTED):
  1. **J locks first.** J reads ACTIVE and writes. A's `saveAndFlush` waits for J's commit and then succeeds, since J changed no version. A's revokes re-check their predicates: an invitation J accepted is no longer `SENT`, and whatever J created gets revoked. Every join commits while the owner is ACTIVE.
  2. **A flushes first.** J's `FOR SHARE` waits for A's commit, reads ARCHIVED and refuses. J's earlier unlocked reads are stale, but J wrote nothing. If A rolls back, J proceeds.
  3. **J's pre-checks pass, then A commits before J's gate.** Same as case 2.
  4. **J2 arrives while A waits behind J** (DS-I2 = DB-I1). PostgreSQL lets a share locker pass a queued updater, so J2 does not wait: it reads ACTIVE, commits before A, and A revokes what J2 created. Unfair, not unsafe: A waits until no join holds the share lock. `lock_timeout` (10 s) bounds each single lock wait, not the total (final review M3): a continuous stream of short overlapping joins holds A off for as long as the overlap lasts, and the same now applies to A1's `update*`, which wait behind in-flight joins (`updateOrganization` behind `createLeague` and `addOrganizationAdmin`). A single join holding the lock for 10 s makes A fail with `55P03` → `PessimisticLockingFailureException`. With no handler, the admin gets a top-level `INTERNAL_ERROR`; nothing is written and the owner stays ACTIVE. Retrying works once the overlap breaks. Accepted residual; nothing prevents it (ruling).
- **Lock order: owner row first, then child rows, on every path.** Archive's real order (DB-M1): owner → invitation → invite_link, then `game_series` at commit (JPQL auto-flush covers only the overlapping query spaces). Joins and creation write nothing before the gate: accept writes at commit, redeem decrements after the gate, and send's prior-row revoke and inserts are deferred (SEQUENCE ids). No join writes the owner row. Paths that never take the owner lock (manual revokes, decline, the sweep, series writers) never wait for it. The wrong archive order (revokes first, owner at commit) deadlocks with an in-flight accept. Task 7 pins accept; unit `InOrder` tests pin "gate before first child write" for the other paths (DB-I3).
- **Rejected.** `OPTIMISTIC_FORCE_INCREMENT` on the owner: joins and admin edits would fail. The invitation row as the serialization point: unlimited redeems and direct adds write no shared row. `FOR UPDATE` for joins: joins would serialize. Revoking in a listener: leaves a window.
- **Residuals (accepted).** `lock_timeout` 10 s bounds every single lock wait (interleaving 4's total is unbounded while joins keep overlapping); a timed-out side gets the top-level error and may retry. A manual `revokeInviteLink` racing the archive can overwrite the marker (O-A2a-3). A decline or revoke that races the archive ends in a terminal state.
- **Pinned by Task 7.** It runs through the real services and checks each waiter's wait site (`awaitWaiterOn`), so a gate on a child row cannot pass. **Cost if wrong:** a member added to an archived owner.

**D5: Organizations.**
- Orgs have only direct add and `createLeague`: `OwnerType` is `LEAGUE | GROUP` (F13), and the org email path throws (F11).
- `addOrganizationAdmin` checks archived under the org share lock, after `ADD`.
- `createLeague`'s unlocked check (`LeagueServiceImpl.java:116-120`, A1's accepted race) becomes `lockArchivedForShare` (DS-M5 = DB-M8).
- Leagues under an archived org stay ACTIVE (A1 F8; PM §3).

**D6: SDL changes.** All additive, except `resolveInvite`'s null contract (D3).
- **New type** in `G:invite/invitation.graphqls`:
  ```graphql
  """
  The League or Group is archived and is not accepting new members. Returned only to the invitation's recipient (for a
  SENT or REVOKED, unexpired invitation) or to a holder of a link that would otherwise still work. Carries no owner id:
  the caller may not be able to read the owner.
  """
  type InvitationOwnerArchivedError implements Error {
    message: String!
    ownerType: OwnerType!
  }
  ```
- **Unions.** `SendInvitationsResult`, `CreateInviteLinkResult` and `ResendInvitationResult` += `LeagueArchivedError | GroupArchivedError`. `AcceptInvitationResult` and `RedeemInviteLinkResult` += `InvitationOwnerArchivedError`. `AddGroupMemberResult` += `GroupArchivedError`. `AddOrganizationAdminResult` += `OrganizationArchivedError`. `AddLeagueMemberResult` and `CreateLeagueResult` already have theirs.
- **Fields.** `InvitePreview.ownerArchived: Boolean!` (D3); its `status` doc becomes `SENT for an actionable token; REVOKED when ownerArchived is true.` Plus `Invitation.ownerArchived: Boolean!` (D9).
- **Docs.** `resolveInvite`: `Returns null when the token is unknown, revoked by an Admin, expired or used up. When the owning League or Group is archived, an invite link that would otherwise still work resolves with ownerArchived = true and status REVOKED.` `InvitationOwnerNotFoundError`: drop "is archived". `InvitationStatus.REVOKED`: `…or its League or Group was archived.` `InviteLink.revokedBy`: `Null when the link was revoked by archiving its League or Group.` `archiveLeague`: `Revokes every pending invitation and active invite link in the same transaction; inviters are not notified. Afterwards nobody can be added: addLeagueMember, sendInvitations, resendInvitation and createInviteLink return LeagueArchivedError; acceptInvitation and redeemInviteLink return InvitationOwnerArchivedError.` `archiveGroup`: the same with `GroupArchivedError`. `archiveOrganization`: `addOrganizationAdmin then returns OrganizationArchivedError.` Each of the eight add, send, resend, create, accept and redeem mutations: one sentence naming its archived answer.

**D7: No V1 edit.** The link marker is `revokedById IS NULL`, under D1's invariant. A revoke-reason column waits for account deletion or email delivery (Later). `invitation_owner_status_idx` and `invite_link_owner_idx` cover the revokes (F4). The gate and D9 read by primary key. **Cost if wrong:** a column and a dev DB reset.

**D8: W-A2a is a schema sync only.** The client has no league, group or org invite or join UI, only game invitations (F16). The one `CreateInviteLinkResult` contract test selects `... on Error`, which stays valid.

**D9: The invitee's in-app invitation says "archived" (PO-A2a-9, DS-I1).**
- **Field.** `Invitation.ownerArchived: Boolean!`, with doc: `True exactly when acceptInvitation would answer this invitation's recipient with InvitationOwnerArchivedError: the owning League or Group is archived and the invitation is SENT or REVOKED and not past expiresAt. owner stays null for a viewer who cannot read it.`
- **Readers.** Whoever can already read the `Invitation`: the invitee (notification #1, the invitee read rule), owner Admins (listings and mutation responses) and the inviter (#2, #3).
- **Disclosure.** `true` adds one bit, the same one accept already gives (the PO-A2a-7 overlap is accepted). ACCEPTED, DECLINED, EXPIRED and past-expiry invitations read `false`. `owner` is unchanged.
- **Resolver.** An `@BatchMapping(typeName = "Invitation", field = "ownerArchived")` in `InvitationFieldController`. It filters the batch to SENT/REVOKED unexpired rows, then calls `OwnerJoinGate.archivedIds(LEAGUE|GROUP, ids)`: one unlocked `select id … where id in (:ids) and status = :archived` per owner type. It skips the owner read gate on purpose: the invitee may not be able to read the owner, and the bit is what accept tells them anyway.
- **Cost if wrong:** remove the field and its resolver.

**Client-visible changes (for the PR):**

| Change | Breaking? |
|---|---|
| Archived owner: send, create, resend, `add{League,Group}Member`, `addOrganizationAdmin` → `*ArchivedError` (before: succeeded) | **Yes** for a caller adding to archived owners; no client does (F16) |
| `acceptInvitation` / `redeemInviteLink` → `InvitationOwnerArchivedError` (before: joined) | Same |
| `archiveLeague` / `archiveGroup` revoke pending invitations and active links | Behaviour |
| `resolveInvite` on an archived owner's live link → `ownerArchived: true`, `status: REVOKED` (before: an unflagged `SENT` preview) | No for a client checking `status`; none queries it |
| New type, union members, two `ownerArchived` fields, docs | No: additive |

## Product-owner decisions

Defaults taken from the PM recommendations; the PR lists them for the product owner to override.

| # | Decision | Default (source) | What each answer costs | Where |
|---|---|---|---|---|
| PO-A2a-1 | Revoke pending invitations and links on archive (a), or refuse only at join (b)? | **(a)** + refuse joins (PM 1, high) | **a:** two bulk updates; honest lists; one-way (PM 7). **b:** lists show "pending" forever | D1, T1 |
| PO-A2a-2 | Archived-specific landing message, or a generic one? | **Specific** (PM 1) | **Specific:** a field, an error type, the marker. **Generic:** null preview; reuse the revoked errors | D3, T4–5 |
| PO-A2a-3 | Nobody can be added to an archived league or group | **Refuse** (PM 2; high on this half) | A gate at 8 call sites; 7 unions gain members | D2, T2–4 |
| PO-A2a-4 | No new admins or leagues on an archived organization | **Refuse** (PM 3, medium; `createLeague` since A1) | One locked check each | D5, T2 |
| PO-A2a-5 | Notify inviters when the archive revokes? | **No** (PM 1) | **Yes:** event, template, copy | D1 |
| PO-A2a-6 | Who is told "archived"? | Callers whose token or call would work on an active owner. Admin-revoked, expired and used-up links keep today's answers (PM 1: "People without a valid invite still see nothing") | **Anyone with a token:** simpler, but a leaked link an admin revoked would show the archived league's name again | D2, D3 |
| PO-A2a-7 | **NEW:** the recipient of an invitation an admin revoked *before* the archive is told "archived" (on accept and by D9) | **Accept** (recipient only, one bit, no id, bounded by the 7-day TTL) | **Exact:** a V1 `revoked_reason` column and a dev DB reset | O-A2a-2 |
| PO-A2a-8 | **NEW:** declining an invitation the archive revoked answers `AlreadyResponded{REVOKED}` | **Keep** (the PM speaks to opening and accepting) | **Archived:** one union member, one catch | D2 |
| PO-A2a-9 | **NEW:** an invitee opening an in-app invitation the archive revoked sees "archived" (PM 1: "behaves the same way when opened") | **Archived**, via `Invitation.ownerArchived` | A field, a batch resolver, two queries. **Generic:** "archived" only from a failed accept | D9, T6 |
| PO-A2a-10 | **NEW:** a former member re-redeeming a link they once used, on an archived owner | **Archived answer**; a current member keeps `alreadyMember: true` | One membership read, one gate call. **Keep:** "already a member" for someone who left | D2, T4 |

## Verified facts (backend `76392551`, client `0fb6f35`)

| # | Claim | Evidence |
|---|---|---|
| F1 | **Accept never reads the owner's status.** Resolve (token: status-agnostic `findByToken`; id: `read`) → recipient (Cerbos `accept` reads neither `status` nor `isExpired`) → `requireSentAndUnexpired` → facades → `ACCEPTED` → event #2 | `J:league/shared/service/impl/InvitationServiceImpl.java:272-315, 487-545`; `P:invitation.yaml`; `G:invite/invitation.graphqls:522-527, 613-628` |
| F2 | **Redeem never reads the owner's status.** `findByToken` → revoked → expired → already redeemed (a redemption-row check, not membership: a *former* member gets `alreadyMember: true` today, active owners included) → exhausted → Cerbos → immediate JPQL decrement → redemption → facades | `InviteLinkServiceImpl.java:163-229, 181-183`; `InviteLinkRepository.java:54-61` |
| F3 | **`resolveInvite` ignores archived, against its doc.** Invitations are looked up `SENT`-only; links return null when revoked, expired or exhausted; status is never read; anonymous. Both `new InvitePreview(` are in this file | `InvitationServiceImpl.java:372-472, 438, 459`; `invitation.graphqls:131-170, 565-573` |
| F4 | **Data model.** `invitation`: pending unique indexes `WHERE status='SENT'`, `invitation_owner_status_idx`. `invite_link`: `revoked_by_id` FK `NO ACTION`, uses CHECK, `invite_link_owner_idx`. No `@Version` (`AbstractAuditingEntity` too); full-row UPDATEs; SEQUENCE ids, so inserts are deferred | `V1:1592-1649`; `J:league/shared/domain/{Invitation,InviteLink}.java`; `J:common/domain/AbstractAuditingEntity.java:16-24` |
| F5 | **Lifecycle writers.** Send auto-revokes a prior `SENT` row, then inserts. Resend extends a `SENT` row. Revoke publishes no event; decline publishes #3. `revokeInviteLink` is the only writer of `revokedAt`/`revokedById`, always sets both, and is idempotent. Rate limiting is in-memory Bucket4j | `InvitationServiceImpl.java:139-270, 317-333`; `InviteLinkServiceImpl.java:97-161`; `LeagueRateLimiter.java:24-28` |
| F6 | **Bulk-update precedent.** `expireOverdue` sets `lastModifiedDate` itself ("bulk updates bypass auditing") | `InvitationRepository.java:54-63` |
| F7 | **Admin order today.** Send and create: owner read gate → `assertOwnerAdmin`. Resend and revoke: invitation read → owner read gate → `assertOwnerAdmin` → lifecycle. Role errors echo `e.getLeagueId()` | `InvitationServiceImpl.java:139-153, 230-270, 504-517`; `InvitationController.java:166-249`; `InviteLinkController.java:100-152` |
| F8 | **Every new league or group membership goes through `createOrReactivate`** (from `addMember` after `ADD`, accept and redeem). Creators are inserted on create. Org admins come only from create and add. Aggregate chat rooms refuse direct adds. No listener or job creates membership | `LeagueMembershipServiceImpl.java:86-129`; `GroupMembershipServiceImpl.java:69-109`; `OrganizationServiceImpl.java:89, 173`; `ChatRoomServiceImpl.requireNotAggregate` |
| F9 | **Archive today.** Load → (league: read) → `ARCHIVE` → idempotent return → setter + `save` → (group: series loaded unordered and unlocked, then `saveAll`) → event. No stale-write catch | `LeagueServiceImpl.java:209-224`; `GroupServiceImpl.java:179-203`; `OrganizationServiceImpl.java:132-146` |
| F10 | **Declared but unproduced `LeagueArchivedError`:** Add (made real here), Promote, Demote, Remove, CreateSeason. Today there are 8 `new *ArchivedError` producers | `G:league/league.graphqls:332-358`; `G:league/season.graphqls:178-181` |
| F11 | **Direct adds.** League and group: require → `ADD`, with no read step. Org: `ADD` → the email branch throws `UnsupportedOperationException`. `createLeague`: `findById` → validate → `CREATE` → unlocked `getArchivedAt()` | `LeagueController.java:223-242`; `GroupMembershipController.java:68-87`; `OrganizationServiceImpl.java:149-178`; `LeagueServiceImpl.java:101-120` |
| F12 | **No owner and no user is ever deleted, and there is no unarchive** | `grep -rn "Repository.delete" J:league J:user` → none on owners or users |
| F13 | **No org invitations:** `OwnerType = LEAGUE \| GROUP` | `G:league-common.graphqls:53-56` |
| F14 | **Notifications.** #1 goes to the invitee (`InvitationReceivedNotification.invitation`, batch-loaded by id). #2, #3 and link-redeemed go to the inviter. Revoke publishes nothing. No email | `LeagueNotificationFanoutListener.java:60-105`; `LeagueNotificationController.java:131-135, 624-631` |
| F15 | **Invitation tokens are never delivered** (no SDL field; only the accept comparison reads it). Link tokens are delivered | `invitation.graphqls:60-97, 363-367` |
| F16 | **Client:** no league, group or org invite or join flow, only game invitations. The only touches are the `createInviteLink` contract test and a typename string | `W:__tests__/lib/graphql-fragments.test.ts:12-26`; `W:__tests__/lib/graphql-result.test.ts:49-65` |
| F17 | **Locking.** `lock_timeout` is 10 s. Neither lock exception has a handler. No lock on owner rows today. Series writers read group status unlocked. Departure cleanup locks series in id order | `application.yaml:12`; `GraphQLExceptionAdvice.java:29-130`; `GameSeriesRepository.java:28-46`; `OccurrenceRsvpServiceImpl.java:262` |
| F18 | **Test seams.** `GameRowLockGate`: `hold` waits 5 s on `locked`; `released.await()` has no timeout. A1's race tests (`ArchiveUpdateRaceIntegrationTest.java:40-46, 113-114, 176-250`). `principal(id, sub)`. `createInviteLinkToken` is **private** (`InvitationOwnerIntegrationTest:274`). Email-invitation rows are inserted directly for token accepts | `GameRowLockGate.java:63-153`; `InvitationIntegrationTest.java:64` |

**Who gets what on an archived owner** (UNLISTED league or any group; "holder" = has a link token; before → after):

| Path | Stranger / no token | Recipient or holder | Member | Admin |
|---|---|---|---|---|
| send, create, resend | not found → same | n/a | role error → same | **Response → `*ArchivedError`** |
| `add*Member`, `addOrganizationAdmin`, `createLeague` | role error → same | n/a | role error → same | **Response → `*ArchivedError`** (`createLeague`: same answer since A1, now locked) |
| accept | NotFound / Mismatch → same | **joined → `InvitationOwnerArchivedError`**; expired, declined or accepted → same | Mismatch | Mismatch |
| redeem | NotFound → same | **joined → new type**; admin-revoked, expired or exhausted → same; prior redeemer: current member → `alreadyMember`, former member → **new type** | as holder | as holder |
| `resolveInvite` | null → same | **SENT preview → `ownerArchived: true`**; dead link → null | — | — |
| `Invitation.ownerArchived` | not readable | **`true` for SENT/REVOKED, unexpired** | not readable | `true` likewise |

No path tells a caller without a working token, invitation or admin role that the owner is archived. The two exceptions are PO-A2a-7 (the recipient of an admin-revoked, unexpired invitation) and PO-A2a-10 (a former member holding a link they redeemed).

## Review Focus

1. **A dead token on an archived owner gets today's answer.** Task 4: `redeem_adminRevokedLink_archivedLeague_returnsInviteLinkRevokedError`, `redeem_expiredLink_archivedGroup_…`, `redeem_exhaustedLink_archivedLeague_…`, `accept_expiredInvitation_archivedLeague_…`. Task 5: `resolveInvite_archiveRevokedLink_pastExpiry_isNull`, `resolveInvite_adminRevokedLink_archivedLeague_isNull`. Task 6: `ownerArchived_isFalseForDeclinedAndExpired`.
2. **Join vs archive in both orders, at the right wait site** (Task 7). `archiveInFlight_*` waiters must block on `for share`; `*InFlight_archiveWaits_*` waiters on `update league|casual_group|organization`. Also `acceptInFlight_archiveWaits_thenRevokesTheRest_noDeadlock` and `joinArrivesWhileArchiveQueued_joinsWithoutWaiting_archiveThenRevokes`.
3. **The gate runs before the first child-row write.** Unit `InOrder` tests pin this; integration row counts cannot (DS-M2). Task 4: `redeem_capped_success_gateBeforeDecrementBeforeRedemption`, `accept_success_gateBeforeFacadeBeforeSave`. Task 3: `resend_success_gateBeforeSave`, `send_success_gateBeforePriorLookupBeforeSave`. Task 2: `createOrReactivate_gateBeforeLookupBeforeSave`.
4. **Revoke selectivity, idempotency, and a losing archive** (Task 1): `archiveLeague_revokesOnlyPendingUnexpiredInvitations_andActiveLinks`, `archiveTwice_secondRevokesNothing`, and the rewritten `staleArchive_afterUpdateCommits_group_…`, where the losing archive revokes nothing.
5. **No owner id or name reaches a recipient or holder.** `acceptInvitation_archivedUnlistedLeague_answerCarriesTypeAndFixedCopyOnly`: fields are exactly `{__typename, message, ownerType}`, and the message has no digit. The `*_mapsToInvitationOwnerArchivedError_withoutId` tests (Task 4). `invitee_notificationInvitation_archiveRevoked_ownerArchivedTrue_ownerStaysNull` (Task 6).

Also pinned: stranger and member parity on every admin path (Tasks 2–3); resend on a pre-A2a `SENT` row (Task 3); PO-A2a-10 in both directions (Task 4); joins not waiting for each other (Task 7).

## Rulings on review findings

- **From the A1 reviews.** DS-M9: revoke *and* guard. DB-I1/DB-M3: real services, and greps forbid any other lock or bulk write. DS-M5/M7: scope greps across all modules, plus parity tests. A1 DB-M1: still Later.
- **DS-I1:** → D9, Task 6, PO-A2a-9.
- **DS-I2 = DB-I1:** D4 interleaving 4 is rewritten, the residual and its PR line are added, and Task 7 gains an overtaking test. No prevention mechanism (ruling).
- **DS-I3:** resend follows the admin order and its union gains the archived errors. `lockIsArchived` is dropped.
- **DB-I2:** Task 1 rewrites the three `staleArchive_*` tests and their comments, and seeds group rows. A no-catch constraint is added. D1 states the exception that surfaces and the wire answer.
- **DB-I3:** send races in both orders, `addMemberInFlight`, success-path `InOrder` tests, and `awaitWaiterOn`. The "on main" sentence is corrected.
- **Design Minors.** DS-M1: footer, error doc and TTL. DS-M2: rationale reworded; Review Focus 3 points at the `InOrder` tests. DS-M3 = DB-M7: invariant restated, Javadoc added, Later item added. DS-M4: the group placeholder writes and A1's two Rule-0 items are back, verbatim. DS-M5 = DB-M8: `createLeague` is gated and gets a race test. DS-M6: four negative tests, plus decline in unit tests. DS-M7: the grep is one file; `resolveInvite_mapsOwnerArchived`; the helper moves to `LeagueTestFixtures`; `ArgumentCaptor`; `@Param`; a fail-fast `hold`. DS-M8: → PO-A2a-10.
- **DB Minors.** DB-M1: the real lock order is stated, plus a Later item. DB-M2: `now` is taken after the flush. DB-M3: plain `@Modifying` with the reason; open-in-view → O-A2a-5. DB-M4: `MANDATORY`, plus a grep. DB-M5: wording. DB-M6: fail-fast, timeouts, try-with-resources.
- **Declined:** none.

## Open issues (plan defaults; the owning task's reviewer confirms or overrides)

- **O-A2a-1: owners archived before A2a.** They keep their `SENT` invitations and active links: there is no backfill, and archive returns early. The gate still refuses every join, resend answers archived, and D3/D9 flag the rows. Only the lists look stale. Dev data only.
- **O-A2a-2: no revoke reason on invitations** (PO-A2a-7). A `REVOKED` invitation token resolves to null. Revisit at the revoke-reason V1 edit (Later).
- **O-A2a-3: manual revoke racing the archive.** `revokeInviteLink` can overwrite `revokedById`, so the holder gets the generic answer. Cosmetic.
- **O-A2a-4: race losers get a top-level `INTERNAL_ERROR`** (A1 O-A1-1). An archive that loses to an update throws `ObjectOptimisticLockingFailureException` at its flush. A side that hits `lock_timeout` throws `PessimisticLockingFailureException`, including D4's starved archive. Retrying works.
- **O-A2a-5: stale reads under open-in-view.** `spring.jpa.open-in-view` is on, so a document that reads an invitation or link it already loaded sees it unchanged after an archive's bulk revoke. Cosmetic (DB-M3).

## File map

- **Create (main, 2):** `J:league/shared/security/OwnerJoinGate.java`, `J:league/shared/controller/dto/error/InvitationOwnerArchivedError.java`.
- **Modify (main, 23 Java):** Repositories: `J:league/shared/repository/{InvitationRepository,InviteLinkRepository}`, `J:league/competition/repository/{LeagueRepository,OrganizationRepository}`, `J:league/casual/repository/GroupRepository`. Services: `J:league/competition/service/impl/{LeagueServiceImpl,OrganizationServiceImpl,LeagueMembershipServiceImpl}`, `J:league/casual/service/impl/{GroupServiceImpl,GroupMembershipServiceImpl}`, `J:league/shared/service/impl/{InvitationServiceImpl,InviteLinkServiceImpl}`. Preview: `J:league/shared/service/dto/InvitePreview`, `J:league/shared/controller/dto/InvitePreviewGraphQLDto`, `J:league/shared/controller/converter/InvitePreviewToInvitePreviewGraphQLDto`. Controllers: `J:league/competition/controller/{LeagueController,OrganizationController}`, `J:league/casual/controller/GroupMembershipController`, `J:league/shared/controller/{InvitationController,InviteLinkController,InvitationFieldController}`. Also: `J:league/exception/LeagueArchivedException` (getter) and `J:league/shared/domain/InviteLink` (Javadoc).
- **Modify (SDL, 4):** `G:invite/invitation.graphqls`, `G:league/{league,organization}.graphqls`, `G:group/group.graphqls`.
- **Create (test):** `T:integration/{ArchiveRevokesInvitesIntegrationTest,ArchivedJoinPathsIntegrationTest,ArchiveJoinRaceIntegrationTest}.java`, `T:league/shared/security/OwnerJoinGateTest.java`.
- **Modify (test):** The seven `*ServiceImplTest`s: League, Organization, LeagueMembership, Group, GroupMembership, Invitation, InviteLink. The five `*ControllerGraphQlTest`s: League, Organization, GroupMembership, Invitation, InviteLink. `SchemaConventionsTest`, plus `T:integration/{GameRowLockGate,ArchiveUpdateRaceIntegrationTest,LeagueTestFixtures,InvitationOwnerIntegrationTest}.java`.

---

### Task 1: Archive revokes pending invitations and active links; A1 race tests rewritten (D1)

**Seat:** `database-reviewer`. **Tier:** most capable. **Skills:** `jpa-patterns`, `postgres-patterns`, `springboot-test-driven-development`.

**Files:**
- Main: `InvitationRepository`, `InviteLinkRepository`; `InviteLink.java` (the D1 invariant in the `revokedById` Javadoc); `LeagueServiceImpl.java:209-224`, `GroupServiceImpl.java:179-203`, and `OrganizationServiceImpl.java:132-146` (only `save` → `saveAndFlush`).
- SDL: the three archive docs, `InvitationStatus.REVOKED`, `InviteLink.revokedBy`.
- Tests: the three service tests (archive `save` stubs → `saveAndFlush`); `ArchiveRevokesInvitesIntegrationTest` (create); `ArchiveUpdateRaceIntegrationTest` (rewrite).

**Interfaces:** produces two update queries. All parameters are `@Param`. Both are plain `@Modifying`, with the Javadoc line "never clearAutomatically: archiveGroup's series cascade is still pending".
- `@Query("update Invitation i set i.status = :to, i.lastEventAt = :now, i.lastModifiedDate = :now, i.lastModifiedBy = :actorId where i.ownerType = :ownerType and i.ownerId = :ownerId and i.status = :from and i.expiresAt > :now") int revokePendingForOwner(OwnerType ownerType, Long ownerId, InvitationStatus from, InvitationStatus to, Instant now, Long actorId)`, called with `SENT, REVOKED`.
- `@Query("update InviteLink l set l.revokedAt = :now, l.lastModifiedDate = :now, l.lastModifiedBy = :actorId where l.ownerType = :ownerType and l.ownerId = :ownerId and l.revokedAt is null and (l.expiresAt is null or l.expiresAt > :now) and (l.usesRemaining is null or l.usesRemaining > 0)") int revokeActiveForOwner(OwnerType ownerType, Long ownerId, Instant now, Long actorId)`.
- The archive services inject these repositories rather than the services: the services would create a cycle through `InvitationOwnerReadGate`.

- [ ] **Step 1: Failing tests**
```java
// LeagueServiceImplTest / GroupServiceImplTest: @Nested ArchiveRevokes
@Test void archive_flushesOwnerBeforeRevokes_withOneInstant() {
  // InOrder saveAndFlush → revokePendingForOwner(LEAGUE, 10L, SENT, REVOKED, captor, actor) → revokeActiveForOwner(…, captor, actor);
  // ArgumentCaptor<Instant>: both revokes got the same instant (no Clock in these services)
}
@Test void archive_alreadyArchived_revokesNothing() { /* verifyNoInteractions(invitationRepository, inviteLinkRepository) */ }
@Test void archiveOrganization_usesSaveAndFlush() { }
// ArchiveRevokesInvitesIntegrationTest (archive via the mutation; rows via JdbcTemplate)
@Test void archiveLeague_revokesOnlyPendingUnexpiredInvitations_andActiveLinks() {
  // SENT, overdue SENT (jdbc), ACCEPTED, DECLINED; links active capped, active unlimited, admin-revoked, expired, exhausted;
  // one SENT + one link on another league → SENT→REVOKED (last_event_at set); overdue stays SENT; others unchanged;
  // active links revoked_at set AND revoked_by_id null; admin-revoked keeps both columns; other league untouched
}
@Test void archiveGroup_revokesItsInvitationsAndLinks_andEndsSeries() { /* series ENDED: catches a clearing @Modifying */ }
@Test void archiveTwice_secondRevokesNothing() { /* a row inserted between the calls stays SENT */ }
@Test void archivedLeague_invitationListing_showsRevoked() { /* invitations(status: null) → REVOKED; inviteLinks(includeInactive: true) revokedBy null */ }
// ArchiveUpdateRaceIntegrationTest: rewrite staleArchive_afterUpdateCommits_{league,group,organization}_failsAndUpdateStands
assertThatThrownBy(() -> outerTx.executeWithoutResult(outer -> {
    leagueRepository.findById(leagueId).orElseThrow();                                          // primed ACTIVE @v0
    innerTx.executeWithoutResult(i -> leagueService.updateLeague(rename, adminPrincipal()));   // commits v0 + 1
    assertThatThrownBy(() -> leagueService.archiveLeague(leagueId, adminPrincipal()))          // fails at its own flush
            .isInstanceOfSatisfying(ObjectOptimisticLockingFailureException.class,
                    e -> assertThat(e.getPersistentClassName()).isEqualTo(League.class.getName()));
})).isInstanceOf(UnexpectedRollbackException.class);  // the participating service marked the outer tx rollback-only
// then the existing JDBC checks (ACTIVE, new name, v0 + 1). Group: seed one SENT invitation and one active link first →
// both unchanged; series ACTIVE. Class Javadoc (:40-46): updates fail at commit, archives at their own flush; :113 stays.
```
- [ ] **Step 2: RED.** Run `./gradlew test --tests "*.LeagueServiceImplTest" --tests "*.GroupServiceImplTest" --tests "*.OrganizationServiceImplTest" --tests "*.ArchiveRevokesInvitesIntegrationTest" --tests "*.ArchiveUpdateRaceIntegrationTest" 2>&1 | tee .superpowers/sdd/plan-A2/a2-t1-red.log`. Expected: The ordering tests fail. The integration tests see `SENT` invitations and unrevoked links. The rewritten `staleArchive_*` tests fail, because today the archive call does not throw (the conflict comes at commit). `archiveTwice` passes as a guard.
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 command plus `--tests "*.GameSeriesIntegrationTest" --tests "*.LeagueChatSyncIntegrationTest"`, then the full suite. **Stop gate:** if the archive surfaces anything other than `ObjectOptimisticLockingFailureException` naming the entity, or the DB shows a reverted state, commit nothing and report BLOCKED.
- [ ] **Step 5: Commit** `feat(leagues): archiving a league or group revokes its pending invitations and active invite links`.

### Task 2: `OwnerJoinGate`; direct adds and `createLeague` refuse an archived owner (D2, D4, D5)

**Seat:** `design`. **Tier:** standard. **Skills:** `graphql-best-practice`, `springboot-security`, `jpa-patterns`.

**Files:**
- Create `OwnerJoinGate`.
- Repositories (each method `@Transactional(propagation = Propagation.MANDATORY)`, with a D4 Javadoc): `LeagueRepository`: `@Query(value = "select status = 'ARCHIVED' from league where id = :id for share", nativeQuery = true) Optional<Boolean> lockArchivedForShare(@Param("id") Long id)`. `GroupRepository`: the same on `casual_group`. `OrganizationRepository`: `select archived_at is not null from organization where id = :id for share`.
- Services: Both `createOrReactivate` (`LeagueMembershipServiceImpl.java:92-116`, `GroupMembershipServiceImpl.java:75-98`) call `ownerJoinGate.requireNotArchived` right after `require{League,Group}`. `addOrganizationAdmin` (`OrganizationServiceImpl.java:149-178`, after `ADD` and before the email branch) and `createLeague` (`LeagueServiceImpl.java:116-120`, replacing the unlocked check) both do `if (organizationRepository.lockArchivedForShare(id).orElse(false)) throw new OrganizationArchivedException(id)`.
- Controllers: `LeagueController.java:223-242` maps `LeagueArchivedException → new LeagueArchivedError(e.getMessage(), input.leagueId())`. `GroupMembershipController.java:68-87` and `OrganizationController.java:164-184` do the same with their input ids.
- SDL: `AddGroupMemberResult` and `AddOrganizationAdminResult` members, plus three doc sentences.
- Tests: `OwnerJoinGateTest`; the membership, organization and league service tests; three controller tests; `SchemaConventionsTest`; `ArchivedJoinPathsIntegrationTest` (create).

**Interfaces:** produces `@Component public class OwnerJoinGate` (field name `ownerJoinGate`), consumed by Tasks 3 and 4. Task 6 adds `archivedIds`.
- `void requireNotArchived(OwnerType, Long ownerId)` throws `League/GroupArchivedException(ownerId)`.
- It share-locks the row until commit. A missing row passes, leaving today's not-found handling.

- [ ] **Step 1: Failing tests**
```java
// OwnerJoinGateTest
@Test void archivedLeague_throwsLeagueArchived() { }  @Test void archivedGroup_throwsGroupArchived() { }  @Test void active_orMissing_passes() { }
// LeagueMembershipServiceImplTest.AddMember (and the Group mirror)
@Test void archived_admin_throwsLeagueArchived_afterAdd() { /* InOrder assertAllowed(ADD) → gate; save never */ }
@Test void archived_nonAdmin_throwsAccessDenied_gateNeverCalled() { }  @Test void archived_existingMember_throwsLeagueArchived() { }
@Test void createOrReactivate_gateBeforeLookupBeforeSave() { /* success path: InOrder gate → findBy…DepartedAtIsNull → save */ }
// OrganizationServiceImplTest / LeagueServiceImplTest.CreateLeague
@Test void addOrganizationAdmin_archived_admin_throwsOrganizationArchived_lockAfterAdd() { }
@Test void createLeague_archivedOrg_orgAdmin_throwsOrganizationArchived_lockAfterCreate() { /* InOrder assertAllowed(CREATE) → lockArchivedForShare; save never */ }
// Controller tests: the three add mutations → __typename, echoed input id, message
@Test void joinUnions_carryTheArchivedAnswer() { /* SchemaConventionsTest.ArchivedFreeze; Map<String, List<String>>; Tasks 3–4 add rows */ }
// ArchivedJoinPathsIntegrationTest
@Test void addLeagueMember_archived_admin_returnsLeagueArchivedError() { }  @Test void addLeagueMember_archived_orgAdmin_returnsLeagueArchivedError() { }
@Test void addLeagueMember_stranger_sameAnswerForArchivedAndActiveUnlistedLeague() { /* guard */ }
@Test void addGroupMember_archived_admin_returnsGroupArchivedError() { }  @Test void addGroupMember_member_sameAnswerForArchivedAndActiveGroup() { /* guard */ }
@Test void addOrganizationAdmin_archived_admin_returnsOrganizationArchivedError() { }  @Test void addOrganizationAdmin_nonAdmin_returnsInsufficientRole() { /* guard */ }
```
- [ ] **Step 2: RED** (`a2-t2-red.log`, gate stubbed so the code compiles). Expected: The archived-admin tests get `Add*Response`. The `InOrder` and `createLeague` tests fail: there is no gate or lock call yet. The union test fails on Group and Org. The guards pass.
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 tests plus `--tests "*.LeagueMembersAccessIntegrationTest" --tests "*.ArchivedWriteFreezeIntegrationTest" --tests "*.InvitationIntegrationTest"`, then the full suite.
- [ ] **Step 5: Commit** `feat(leagues): adding members, org admins or leagues to an archived owner is refused under a share lock`.

### Task 3: Invitation send, resend and link creation refuse an archived owner (D2)

**Seat:** `design`. **Tier:** standard.

**Files:**
- Services: the gate goes in after the owner-admin check in each method. `sendInvitations` (`InvitationServiceImpl.java:139-228`): after `assertOwnerAdmin(SEND)`, before the empty/cap/email checks. `resendInvitation` (`:230-250`): after `assertOwnerAdmin(SEND)`, **before** `requireSentAndUnexpired`. `createInviteLink` (`InviteLinkServiceImpl.java:97-138`): after `assertOwnerAdmin(CREATE)`.
- `LeagueArchivedException` gains `Long getLeagueId()`.
- Controllers: Send and create (`InvitationController.java:166-190`, `InviteLinkController.java:100-118`) map to `*ArchivedError(msg, input.owner().leagueId()|groupId())`. Resend (`InvitationController.java:192-212`) maps to `(msg, e.getLeagueId()|e.getGroupId())`.
- SDL: three unions; the send, resend and create docs; `InvitationOwnerNotFoundError`'s doc.
- Tests: both service tests, both controller tests, `SchemaConventionsTest`, `ArchivedJoinPathsIntegrationTest`.

**Interfaces:** consumes `OwnerJoinGate`; produces `LeagueArchivedException.getLeagueId()`. Service signatures are unchanged.

- [ ] **Step 1: Failing tests**
```java
// InvitationServiceImplTest.SendInvitations
@Test void archived_admin_throwsLeagueArchived_beforeCapAndEmailChecks() { /* 201 email recipients: still LeagueArchived; rateLimiter never */ }
@Test void archived_emptyRecipients_throwsLeagueArchived() { }  @Test void archived_nonAdmin_throwsInsufficientRole_gateNeverCalled() { }
@Test void send_success_gateBeforePriorLookupBeforeSave() { /* InOrder gate → findByOwnerTypeAndOwnerIdAndInviteeUserIdAndStatus → save */ }
// .ResendInvitation
@Test void archived_revokedInvitation_throwsLeagueArchived_beforeLifecycle_noSave() { }
@Test void resend_success_gateBeforeSave() { /* InOrder assertOwnerAdmin → gate → save */ }
// InviteLinkServiceImplTest.CreateInviteLink
@Test void archived_admin_throwsGroupArchived_beforeValidation() { /* maxUses 0: still GroupArchived */ }
// Controller tests: send/create echo the input owner id; resend echoes the exception's owner id
// SchemaConventionsTest: Send, CreateInviteLink, ResendInvitation → [LeagueArchivedError, GroupArchivedError]
// ArchivedJoinPathsIntegrationTest
@Test void sendInvitations_archivedLeague_admin_returnsLeagueArchivedError() { }  @Test void sendInvitations_stranger_sameAnswerForArchivedAndActiveUnlistedLeague() { /* guard */ }
@Test void createInviteLink_archivedGroup_admin_returnsGroupArchivedError() { }  @Test void createInviteLink_member_sameAnswerForArchivedAndActiveGroup() { /* guard */ }
@Test void resendInvitation_archivedLeague_returnsLeagueArchivedError() { }
@Test void resendInvitation_sentRowOnPreA2aArchivedLeague_returnsLeagueArchivedError_rowStaysSent() { /* status set ARCHIVED via jdbc, no revoke */ }
```
- [ ] **Step 2: RED** (`a2-t3-red.log`). Expected: The archived-admin tests get responses. The `InOrder` tests fail. Resend gets `AlreadyResponded` or a response. The union test fails. The guards pass.
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 tests plus `--tests "*.InvitationOwnerIntegrationTest" --tests "*.InvitationListingIntegrationTest"`, then the full suite.
- [ ] **Step 5: Commit** `feat(leagues): sendInvitations, resendInvitation and createInviteLink refuse an archived owner`.

### Task 4: Accept and redeem answer `InvitationOwnerArchivedError` (D2, D6; PO-A2a-10)

**Seat:** `design` (disclosure and precedence). **Tier:** most capable.

**Files:**
- Create `InvitationOwnerArchivedError`: the record `(String message, OwnerType ownerType)` and `static forOwner(OwnerType)`, which holds the copy.
- Services: `acceptInvitation` (`InvitationServiceImpl.java:272-315`) and `redeemInviteLink` (`InviteLinkServiceImpl.java:163-229`) follow D2. In redeem: The revoked check (`:171-173`) becomes `revokedById != null`. The already-redeemed branch (`:181-183`) checks current membership with the injected `League/GroupMembershipRepository.findBy…AndUserIdAndDepartedAtIsNull`. A non-member goes to the gate. The gate and the defensive revoked check go after `assertAllowed(REDEEM)` (`:192`) and before the decrement (`:195`).
- Controllers: accept (`InvitationController.java:232-249`) and redeem (`InviteLinkController.java:136-152`) map `League/GroupArchivedException` to `forOwner(LEAGUE|GROUP)`.
- SDL: the type, two unions, two docs.
- Tests: Both service tests. `revoked_throwsRevoked` (`InviteLinkServiceImplTest:384`) gains `setRevokedById(9L)`. Both controller tests, `SchemaConventionsTest`, `ArchivedJoinPathsIntegrationTest`. `createInviteLinkToken` moves to `LeagueTestFixtures` as package-private, and `InvitationOwnerIntegrationTest` uses it from there.

**Interfaces:** consumes `OwnerJoinGate`. Produces `InvitationOwnerArchivedError(String, OwnerType)` and `forOwner(OwnerType)`.

- [ ] **Step 1: Failing tests**
```java
// InvitationServiceImplTest.AcceptInvitation
@Test void archived_recipient_sent_throwsLeagueArchived_beforeLifecycle() { /* InOrder assertRecipient → gate; facades never */ }
@Test void archived_recipient_revokedUnexpired_throwsLeagueArchived() { }  @Test void archived_recipient_expired_throwsExpired_gateNeverCalled() { }
@Test void archived_recipient_declined_throwsAlreadyRespondedDeclined_gateNeverCalled() { /* catches gating every status */ }
@Test void archived_nonRecipient_throwsMismatch_gateNeverCalled() { }
@Test void accept_success_gateBeforeFacadeBeforeSave() { /* InOrder gate → leagueMembershipFacade.createOrReactivate → invitationRepository.save */ }
// InviteLinkServiceImplTest.RedeemInviteLink
@Test void archiveRevokedLink_throwsGroupArchived_decrementNever() { }  @Test void adminRevokedLink_archivedOwner_throwsRevoked_gateNeverCalled() { }
@Test void archiveRevokedLink_ownerNotArchived_throwsRevoked() { /* defensive */ }
@Test void redeem_capped_success_gateBeforeDecrementBeforeRedemption() { /* InOrder gate → decrementUsesRemaining → redemption save */ }
@Test void priorRedeemer_currentMember_returnsAlreadyMember_gateNeverCalled() { /* guard */ }
@Test void priorRedeemer_formerMember_archivedOwner_throwsGroupArchived() { }
@Test void priorRedeemer_formerMember_activeOwner_returnsAlreadyMember() { /* guard: active behaviour unchanged (Flagged) */ }
// Controller tests: …_mapsToInvitationOwnerArchivedError_withoutId (fields {__typename, message, ownerType} only)
// SchemaConventionsTest: invitationOwnerArchivedError_hasNoIdField(); Accept/Redeem unions → [InvitationOwnerArchivedError]
// ArchivedJoinPathsIntegrationTest
@Test void acceptInvitation_archivedUnlistedLeague_answerCarriesTypeAndFixedCopyOnly() { /* no membership; no digit in message */ }
@Test void accept_byToken_archivedGroup_returnsInvitationOwnerArchivedError() { /* email row inserted directly; verified-email recipient */ }
@Test void accept_expiredInvitation_archivedLeague_returnsInvitationExpiredError() { }
@Test void redeem_archivedLeague_returnsInvitationOwnerArchivedError_noMembershipNoPlayer() { }
@Test void redeem_adminRevokedLink_archivedLeague_returnsInviteLinkRevokedError() { }  @Test void redeem_expiredLink_archivedGroup_returnsInviteLinkExpiredError() { }
@Test void redeem_exhaustedLink_archivedLeague_returnsInviteLinkExhaustedError() { /* catches the gate moved above exhausted */ }
@Test void redeem_formerMemberReRedeems_archivedGroup_returnsInvitationOwnerArchivedError() { }
```
- [ ] **Step 2: RED** (`a2-t4-red.log`). Expected: Accept and redeem on an archived owner get `AlreadyResponded{REVOKED}` / `InviteLinkRevokedError` (after Task 1). The `InOrder` tests fail. A former member on an archived owner gets `alreadyMember: true`. The guards pass.
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 tests plus `--tests "*.InvitationIntegrationTest" --tests "*.InvitationOwnerIntegrationTest" --tests "*.LeaguePersonaJourneyIntegrationTest"`, then the full suite.
- [ ] **Step 5: Commit** `feat(leagues): accepting an invitation or redeeming a link into an archived owner says it is archived`.

### Task 5: `resolveInvite` flags an archived owner (D3)

**Seat:** `design`. **Tier:** cheap.

**Files:**
- `InvitePreview` and `InvitePreviewGraphQLDto` gain `boolean ownerArchived`; the converter maps it.
- `resolveInvite`/`buildPreview` (`InvitationServiceImpl.java:372-472`) follow D3 and read the status from the entity `buildPreview` already loads.
- SDL: the field, the status doc, and `resolveInvite`'s doc.
- Tests: `InvitationServiceImplTest` (`revokedLink_returnsEmpty`, `:700`, gains `setRevokedById(9L)`), `InvitationControllerGraphQlTest`, `ArchivedJoinPathsIntegrationTest`.

**Interfaces:** `resolveInvite(String)` is unchanged. `InvitePreview` appends `boolean ownerArchived`; both constructions are in `InvitationServiceImpl` (F3).

- [ ] **Step 1: Failing tests**
```java
// InvitationServiceImplTest.ResolveInvite
@Test void archiveRevokedLink_archivedLeague_returnsFlaggedPreview() { /* ownerArchived true, status REVOKED */ }
@Test void activeLink_archivedGroup_returnsFlaggedPreview() { /* pre-A2a data */ }
@Test void adminRevokedLink_archivedLeague_isEmpty() { }  @Test void exhaustedLink_archivedGroup_isEmpty() { }
@Test void resolveInvite_archiveRevokedLink_pastExpiry_isNull() { /* catches the archived branch moved above expiry */ }
@Test void activeLink_activeLeague_ownerArchivedFalse_statusSent() { /* guard */ }  @Test void revokedInvitationToken_archivedLeague_isEmpty() { }
@Test void resolveInvite_mapsOwnerArchived() { /* InvitationControllerGraphQlTest */ }
// ArchivedJoinPathsIntegrationTest (anonymous)
@Test void resolveInvite_linkRevokedByArchive_returnsOwnerArchivedTrue() { }  @Test void resolveInvite_adminRevokedLink_archivedLeague_isNull() { }
```
- [ ] **Step 2: RED** (`a2-t5-red.log`). Expected: the flagged-preview tests get an empty result or an unflagged preview; the empty-result tests are guards.
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 tests plus `--tests "*.InvitationIntegrationTest"`, then the full suite.
- [ ] **Step 5: Commit** `feat(leagues): resolveInvite tells a link holder that the league or group is archived`.

### Task 6: `Invitation.ownerArchived` for the invitee's in-app view (D9, PO-A2a-9)

**Seat:** `design` (disclosure). **Tier:** cheap.

**Files:**
- `OwnerJoinGate.archivedIds(OwnerType, Collection<Long>)`: takes no lock, and empty input runs no query.
- `LeagueRepository`: `@Query("select l.id from League l where l.id in :ids and l.status = :status") Set<Long> findIdsByIdInAndStatus(@Param("ids") Collection<Long> ids, @Param("status") LeagueStatus status)`. `GroupRepository`: the same with `GroupStatus`.
- `InvitationFieldController`: `@BatchMapping(typeName = "Invitation", field = "ownerArchived") Map<InvitationGraphQLDto, Boolean>` (D9).
- SDL: the field and its doc.
- Tests: `OwnerJoinGateTest`, `ArchivedJoinPathsIntegrationTest`, `SchemaConventionsTest`.

**Interfaces:** consumes `OwnerJoinGate` (Task 2) and the revoke (Task 1). Produces `Set<Long> archivedIds(OwnerType, Collection<Long>)`.

- [ ] **Step 1: Failing tests**
```java
@Test void archivedIds_queriesOncePerOwnerType_emptyInputNoQuery() { /* OwnerJoinGateTest: batched, not N+1 */ }
// ArchivedJoinPathsIntegrationTest
@Test void invitee_notificationInvitation_archiveRevoked_ownerArchivedTrue_ownerStaysNull() {
  // UNLISTED league; notifications { … on InvitationReceivedNotification { invitation { status ownerArchived owner { id } } } }
}
@Test void ownerArchived_isFalseForDeclinedAndExpired() { }  @Test void admin_invitationsListing_ownerArchivedPerRow_activeLeagueFalse() { }
```
- [ ] **Step 2: RED** (`a2-t6-red.log`): add the SDL field with a stub resolver returning `false`, so the tests fail on the value.
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 tests plus `--tests "*.LeagueNotificationControllerGraphQlTest" --tests "*.InvitationListingIntegrationTest"`, then the full suite.
- [ ] **Step 5: Commit** `feat(leagues): an invitee's invitation says when its league or group is archived`.

### Task 7: Pin D4 through the real services, in both orders, at the right wait site

**Seat:** `database-reviewer`. **Tier:** most capable. **Skills:** `jpa-patterns`, `postgres-patterns`.

**Files:** tests only, no main code.
- `T:integration/GameRowLockGate.java`: Add `static GameRowLockGate holding(PlatformTransactionManager tm, JdbcTemplate jdbc, String label, Runnable step)`. The holder transaction runs a **real service call** and keeps its locks until `release()`. Add `void awaitWaiterOn(String sqlFragment)`: the existing recursive chain, filtered on `pg_stat_activity.wait_event_type = 'Lock' and query ilike '%' || ? || '%'`. `hold()` polls `holder.isDone()` while awaiting `locked` and rethrows the holder's exception. `released.await` gets a timeout.
- Create `ArchiveJoinRaceIntegrationTest`. Each test uses the gate in try-with-resources, as `LogoIntegrationTest.java:426` does.

**Why this construction.** `awaitWaiterOn` proves the waiter blocks on the **owner** row: not on a child row, and not by luck. A1's primed construction tests optimistic checks, where nothing blocks. Holders call services with a fresh `principal(id, sub)`. Waiters go through GraphQL and return `__typename`.

| Test | Holder (tx open) | Waiter (wait site) | Assert after `release()` |
|---|---|---|---|
| `archiveInFlight_accept_waitsThenGetsOwnerArchived_noMembership` | `archiveLeague` | invitee accept (`for share`) | new type; no membership or player; invitation `REVOKED` |
| `archiveInFlight_redeemCapped_waitsThenGetsOwnerArchived_usesUnchanged` | `archiveGroup` | redeem (`for share`) | new type; uses unchanged; no redemption |
| `archiveInFlight_addLeagueMember_waitsThenGetsLeagueArchived` | `archiveLeague` | `addLeagueMember` (`for share`) | `LeagueArchivedError`; no membership |
| `archiveInFlight_createInviteLink_waitsThenGetsLeagueArchived` | `archiveLeague` | create (`for share`) | `LeagueArchivedError`; link count unchanged |
| `archiveInFlight_sendInvitations_waitsThenGetsLeagueArchived_noNewSentRow` | `archiveLeague` | send (`for share`) | `LeagueArchivedError`; no `SENT` row |
| `archiveInFlight_resend_waitsThenGetsLeagueArchived` | `archiveLeague` | resend (`for share`) | `LeagueArchivedError`; row `REVOKED`, `expires_at` unchanged |
| `archiveInFlight_addOrganizationAdmin_waitsThenGetsOrganizationArchived` | `archiveOrganization` | add admin (`for share`) | `OrganizationArchivedError`; no admin row |
| `archiveInFlight_createLeague_waitsThenGetsOrganizationArchived` | `archiveOrganization` | `createLeague` (`for share`) | `OrganizationArchivedError`; no league row |
| `acceptInFlight_archiveWaits_thenRevokesTheRest_noDeadlock` | accept(X) | `archiveLeague` (`update league`) | archive succeeds; X `ACCEPTED`, member active; Y `REVOKED`; link archive-revoked; holder committed |
| `redeemInFlight_archiveWaits_memberJoinedBeforeArchive` | redeem (capped 5) | `archiveGroup` (`update casual_group`) | member active; uses 4; link archive-revoked |
| `sendInvitationsInFlight_archiveWaits_thenRevokesTheNewInvitations` | send 2 (one replaces a prior `SENT`) | `archiveLeague` (`update league`) | both new rows and the prior one `REVOKED`; no unique violation |
| `addMemberInFlight_archiveWaits_memberStaysActive` | `addLeagueMember` | `archiveLeague` (`update league`) | archive succeeds; membership active |
| `createInviteLinkInFlight_archiveWaits_thenRevokesTheNewLink` | create | `archiveGroup` (`update casual_group`) | new link archive-revoked |
| `joinArrivesWhileArchiveQueued_joinsWithoutWaiting_archiveThenRevokes` | redeem J1 (unlimited) | `archiveLeague` queued (`update league`); then J2's redeem runs **to completion** before `release()` | J2 succeeded while A waited; after release A succeeds, both members active, link archive-revoked (interleaving 4) |
| `joinInFlight_secondJoinDoesNotWait` | redeem (user A, unlimited) | redeem (user B) | B completes within 5 s while the holder is open |

- [ ] **Step 1: Precheck.** `grep -c '"select .* for share"'` on the three owner repositories → 1 each.
- [ ] **Step 2: Run** `./gradlew test --tests "com.wilton.playground.integration.ArchiveJoinRaceIntegrationTest" 2>&1 | tee .superpowers/sdd/plan-A2/a2-t7.log`. Expected: all pass (guards on the branch). On `main` they would fail. The waiter either does not block (adds, create, send, `createLeague`), or it blocks on the child row the archive revoked (accept, resend, capped redeem) and then answers with a success or a non-archived type. In both cases `awaitWaiterOn("for share")` fails. **Stop gate.** Commit nothing and report BLOCKED with the log if: `awaitWaiterOn` times out; an `archiveInFlight_*` waiter answers a success type or leaves a row; an `*InFlight_archiveWaits_*` test deadlocks (`40P01`) or its holder fails to commit; `joinInFlight_*` or J2 waits.
- [ ] **Step 3:** Run the full suite.
- [ ] **Step 4: Commit** `test(leagues): pin that joins and archives serialize on the owner row in both orders`.

### Task 8: A2a ready gate (tier: cheap)

- [ ] **Step 1:** `./gradlew clean assemble -x test` → BUILD SUCCESSFUL.
- [ ] **Step 2:** `./gradlew spotlessApply && git diff --exit-code` → exit 0.
- [ ] **Step 3:** `./gradlew test 2>&1 | tee .superpowers/sdd/plan-A2/a2-all.log` → all pass, including `ModularityTests` and `SchemaConventionsTest`. Record the totals.
- [ ] **Step 4: Scope checks** (`…` = `git diff main -- src/main`):
  - `git diff main --name-only -- src/main | grep -vE '^src/main/(java/com/wilton/playground/league/|resources/graphql/)'` → empty. `git diff main --stat -- cerbos/policies src/main/resources/db src/main/java/com/wilton/playground/league/package-info.java build.gradle.kts` → empty.
  - `--diff-filter=A -- src/main` → the 2 created files. `--diff-filter=M` → the File map's 27 (23 Java + 4 SDL).
  - `… | grep -nE '^\+.*"select .* for share"'` → 3. `… | grep -cE "^\+.*propagation = Propagation.MANDATORY"` → 3. `… | grep -nE "^\+.*@Modifying"` → 2, both in `J:league/shared/repository/`.
  - `… | grep -nE "^\+.*(@Lock|FOR UPDATE|for update|isolation\s*=|@OptimisticLock|createNativeQuery|jdbcTemplate\.update|clearAutomatically = true)"` → none. `grep -c saveAndFlush` → 1 per archive impl, with no surrounding `catch`.
  - `… | grep -nE "^\+.*log\.(trace|debug|info|warn|error)"` → none. `… | grep -nE '^\+.*(Exception|Error)\(.*[Tt]oken'` → none.
  - `grep -rn "new LeagueArchivedError\|new GroupArchivedError\|new OrganizationArchivedError" src/main` → **17** (8 existing; 3 adds; send, create and resend × 2). `grep -rnF "InvitationOwnerArchivedError.forOwner(" src/main` → 4 (without `-F` the dot also matches the factory's own declaration).
  - `grep -rn "ownerJoinGate.requireNotArchived(" src/main` → **8** (2 `createOrReactivate`, send, resend, accept, create, redeem × 2). `grep -rn "organizationRepository.lockArchivedForShare(" src/main` → **2**. `grep -rn "ownerJoinGate.archivedIds(" src/main` → `InvitationFieldController` only.
- [ ] **Step 5: Phase 4 greps** (`springboot-verification`): no new `System\.out\.print`, `password\s*=\s*"`, `sk-`, `api_key`.
- [ ] **Step 6: Phase 5 diff review.** Every path follows D2's order: the gate comes after authorization and before the first write. Archives run `saveAndFlush` → `now` → cascade → revokes. Errors echo only input ids; resend echoes the owner id it authorized. `InvitationOwnerArchivedError` has no id. The docs match D6 and D9.
- [ ] **Step 7: PR description.** The VERIFICATION REPORT and **"No DB change"**. The client-visible table, stating that no client code calls these mutations or queries. D1–D5 and D9, one line each. The PO-A2a-1…10 defaults, with the NEW ones marked. **Accepted residuals:** O-A2a-1…5, plus: *"A steady stream of overlapping joins on one league or group can hold off an archive until the 10 s lock timeout; the admin then gets a generic error, nothing is changed, and retrying works."* **Flagged, not fixed:** the Later slices; the unproduced `LeagueArchivedError` members; the email branches that throw `UnsupportedOperationException`; on ACTIVE owners, a former member re-redeeming a link gets `alreadyMember: true` and is not re-added (unchanged). No `.claudedoc` links. Mark ready only when the report says READY.

---

## W-A2a: Client PR

**Goal:** Commit the A2a schema. No client code calls the changed mutations or queries (F16), so this is a schema sync with no new test (D8).

**Merge order (not lockstep):** A2a READY and merged → pull `../playground-backend` to `main` → W-A2a.

| Backend change | Breaks the unmodified client? | Evidence | Action |
|---|---|---|---|
| Archived refusals on add, send, resend, create, accept and redeem | No: never called | F16 | none |
| Union members, the new type, docs | No: the only selection (the `createInviteLink` contract test) uses `... on Error`, `AuthorizationError` and `InvalidInputError` | `W:__tests__/lib/graphql-fragments.test.ts:12-26` | W1 |
| The two `ownerArchived` fields | No: never queried | F16 | W1 |

### Task W1: Sync the schema (tier: cheap)

- [ ] **Step 1:** `git -C ../playground-backend status --porcelain -- src/main/resources/graphql` is empty, and `HEAD` equals `origin/main` after the merge.
- [ ] **Step 2:** `npm run schema:sync`.
- [ ] **Step 3: Verify.** `grep -c "^type InvitationOwnerArchivedError implements Error" schema.graphqls` = 1. For `U` in `RedeemInviteLinkResult` and `AcceptInvitationResult`: `grep -A8 "^union $U" schema.graphqls | grep -c InvitationOwnerArchivedError` = 1. For `U` in `SendInvitationsResult`, `CreateInviteLinkResult` and `ResendInvitationResult`: `grep -A10 "^union $U" schema.graphqls | grep -c "LeagueArchivedError\|GroupArchivedError"` = 2. `grep -c "ownerArchived: Boolean!" schema.graphqls` = 2. `git diff --stat` shows only `schema.graphqls`.
- [ ] **Step 4: Commit** `chore(schema): sync schema.graphqls with backend after A2a`. Commit before Step 5, because the contract tests read `HEAD:schema.graphqls`.
- [ ] **Step 5:** `npm test 2>&1 | tee /tmp/wa2a-unit.txt` and `npx tsc --noEmit 2>&1 | tee /tmp/wa2a-tsc.txt` → pass.

### Task W2: W-A2a ready gate (tier: cheap)

- [ ] `npm run lint` and `npm run build` pass. `npx playwright test 2>&1 | tee /tmp/wa2a-pw.txt` (bare, three browsers) passes. `git diff main --stat` shows only `schema.graphqls`.
- [ ] **PR description:** The schema is generated from backend `main` after A2a. The client-visible changes, with "no client code calls them". The invite landing page, the invitation view and their copy arrive with the invite UI. No `.claudedoc` links; end with the Claude Code line.

---

## Later

In the PM's suggested order:
1. **A2b: close the books (PM 4).** Cancel upcoming games; the notification choice (A or B) is a PO call. Freeze results, forfeit, reschedule, schedule, seasons, teams, rosters, players and score edits on archived leagues. This makes `CreateSeasonResult`'s member real. Freeze the four group placeholder-player writes (DS-M4). Add the pre-archive summary. Group future games are a PO call. `reportGameIssue` stays open.
2. **A2c: exits and roles (PM 2, 3).** The last admin may leave. Refuse promote and demote. Decide on `RemoveLeagueMemberResult`'s contradictory member. PO: may an org be archived while it has active leagues?
3. **A2d: "my" lists (PM 5).**
4. **Operator takedown (PM 6):** a launch blocker.
5. **Unarchive (PM 7):** not planned. If it is ever built, revocations stay revoked, and D4 and A1 D4 must be revisited.

Also:
- **Revoke-reason column.** Add it to `invitation` and `invite_link` when account deletion or email delivery lands. Until then, account deletion must not null `invite_link.revoked_by_id` (DS-M3, DB-M7, O-A2a-2).
- **Series lock order.** `archiveGroup`'s cascade should update series in id order, or lock them with `findByGroupIdAndStatusOrderByIdAsc` (DB-M1).
- **League Rule 0:** a read step for `createScheduledGame(s)` (strangers get `LeagueNotFoundError` on UNLISTED) and for any other league mutation lacking it.
- **Group Rule 0** across every group mutation: update, archive, membership, players (O-A1-2).
- Decline on an archived owner (PO-A2a-8).
- The email branches that throw `UnsupportedOperationException`.
- `InviteLink`'s full-row lost update.
- A1 DB-M1.
- The client invite UI and copy.

## Self-review notes

- **Spec coverage.** PM 1 → D1, D3, D9, PO-A2a-1/2/5/9. PM 2–3 ("no adding") → D2, D5, PO-A2a-3/4/10. PM 7 → D1 and Later 5. The rest of the PM's items → Later. Brief items: 1 and 5 → F1–F3, F5, F7, F8, F11 and the who-gets-what table; 2 → F4; 3 → F9, D1; 4 → D4; 6 → F10; 7 → F14, D9, PO-A2a-5; 8 → F16 and the W table. Every review finding has a ruling.
- **Interfaces between tasks.** Task 1: the revokes. Task 2: `requireNotArchived` (field `ownerJoinGate`) and three `lockArchivedForShare`. Task 3: `LeagueArchivedException.getLeagueId()`. Task 4: `forOwner`. Task 5: `InvitePreview.ownerArchived`. Task 6: `archivedIds` and two `findIdsByIdInAndStatus`. `lockIsArchived` no longer exists.
- **Order and dependencies.** 1 → 2 → 3 → 4. Task 5 needs Task 1; Task 6 needs Tasks 1 and 2; Task 7 needs Tasks 1–4; Task 8 runs last.
- **Gate counts.** Files: 2 created, 27 modified (23 Java + 4 SDL). Locks and bulk writes: 3 share-lock queries, 3 `MANDATORY`, 2 `@Modifying`. Call sites: 17 `new *ArchivedError`, 4 `forOwner(`, 8 `requireNotArchived`, 2 org lock calls. W1: 2 `ownerArchived`; three unions with two members each.
- **Review Focus.** Each listed test is in a task's Step 1.
- **Commit greenness.** Each task lands its union members with their producers. Task 1 migrates the stubs and rewrites A1's tests. Tasks 4 and 5 fix the revoked-link fixtures; Task 4 moves the helper. Task 7 is tests only. W1 commits the schema before the contract tests read it.
