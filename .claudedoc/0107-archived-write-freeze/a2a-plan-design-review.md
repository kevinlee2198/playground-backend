# A2a plan review — design seat (API / architecture / security)

**Plan:** `plan-A2a.md` · **Backend:** `main` @ `76392551` · **Client:** `main` @ `0fb6f35` · **Reviewer seat:** `design` (+ `graphql-best-practice` as criteria) · **Mode:** read-only, no test runs.

## Summary

The plan is sound. It revokes in the archive transaction, gates joins under a share lock on the owner row, keeps the C2 order on admin paths, adds an owner-id-free error for recipients and link holders, and flags `resolveInvite`. I re-derived the join inventory from the SDL, the services, the listeners and the jobs. It is complete: every new league or group membership goes through the two `createOrReactivate` methods, org admins come only from `addOrganizationAdmin`/`createOrganization`, aggregate chat rooms refuse direct adds, and no listener or job creates membership. Leave, remove, decline and both revokes are correctly left open.

Every "Verified facts" row a decision rests on checks out against the code. The exceptions are small: one wrong reason (F12/D1 cites owners instead of users), one wrong count (Task 5's `new InvitePreview(` grep finds 1 file, not 2), and one helper that is private (`createInviteLinkToken`). Before this plan is implemented:
- one product requirement has no design: the invitee's in-app view of a pending invitation (DS-I1);
- one claim in the concurrency argument is false: a join that arrives while the archive waits does not queue behind it (DS-I2);
- one admin path breaks the plan's own error convention: `resendInvitation` (DS-I3).

No Critical findings.

Spot-checks run (read-only, on `main`):
- `new {League,Group,Organization}ArchivedError` → **8** producers (`OrganizationController:142`, `LeagueController:174,200`, `GameSeriesController:121,147,340`, `LeagueScheduleController:200`, `GroupController:150`). Plan says 8 ✓.
- `for share` in `src/main` → **0**. `saveAndFlush` in `src/main` → **0**. `InvitationOwnerArchivedError` → **0** ✓.
- Membership creation sites: `LeagueMembershipServiceImpl:94-116`, `GroupMembershipServiceImpl:77-98` (called by `addMember` and by `InvitationServiceImpl:288-302` / `InviteLinkServiceImpl:214-221`), the creators at `LeagueServiceImpl:151` / `GroupServiceImpl:127`, and the org admins at `OrganizationServiceImpl:89,173`. `LeaguePlayerServiceImpl.createOrReactivatePlayer` is reached only through the facade. ✓ F8.
- `setRevokedAt` / `setRevokedById` writers: only `InviteLinkServiceImpl:158-159`. No user or owner delete anywhere in `src/main`. ✓ (see DS-M3 for the stated reason).
- Cerbos `invitation.yaml` `accept`/`decline` rules do not read `status`/`isExpired`, so a REVOKED invitation's recipient does reach the gate (D2 accept order is reachable) ✓.
- `ChatRoomServiceImpl.addChatRoomMember` → `requireNotAggregate(chatRoom)`, so a league or group room cannot be joined around the gate ✓.

---

## Critical

None.

---

## Important

### DS-I1 — The invitee's in-app invitation never says "archived"; only a failed accept does
- **Plan:** D2 "Recipient and holder paths"; D3 "Invitation tokens … never delivered today (F15), so no user sees this case"; PO table (no row); W-A2a "invite landing page … arrives with the invite UI".
- **Evidence:** Invitations reach users in-app by id, not by token:
  - `InvitationReceivedNotification.invitation: Invitation` (`G:league/notification.graphqls:18-25`).
  - The invitee reads `Invitation{status, ownerType, invitedBy}`, and `owner` "stays null until they can read the aggregate" (`G:invite/invitation.graphqls:55-56, 65`).
  - After D1 the row reads `status: REVOKED`, exactly like an admin revoke. Nothing on `Invitation` carries the owner's state.
  - The only "archived" signal is `acceptInvitation`'s new error, but a client will not offer Accept on a REVOKED invitation.
- **Why it matters:** PM §1, "What the invitee sees": *"A pending invitation in the invitee's notifications behaves the same way when opened"*, i.e. it says archived and has no Join button. Under the plan, Sam taps the notification and sees "This invitation was revoked." D3's reasoning covers only tokens. The in-app path, which is the one that exists today, is silently decided as "generic message". PO-A2a-2 chose the specific message.
- **Change (pick one and record it as a PO row):**
  - **(a) Read-side flag:** `Invitation.ownerArchived: Boolean!`, "True when the owning League or Group is archived; acceptInvitation then returns InvitationOwnerArchivedError". It is visible to whoever can read the invitation (the recipient and owner admins), so it discloses no more than accept already does, including the PO-A2a-7 case. Resolve it with one batched `status` read by id (`select id from league where id in (:ids) and status = 'ARCHIVED'`, and the same for `casual_group`), not through the owner read gate. The recipient cannot read the owner, and the bit is what accept tells them anyway. Cost: 1 SDL field, 1 `@BatchMapping`, 2 repository methods, tests. This would sit in Task 5.
  - **(b) Explicit deferral:** a new PO-A2a-9, "in-app invitation view shows the generic revoked copy; 'archived' appears only if the client calls accept". The PR then lists it as a deviation from PM §1, and Later gains the read flag.
- I recommend (a). It closes the one PM-1 surface users can actually reach today.

### DS-I2 — D4 interleaving 4 is false: share lockers overtake a waiting archive, so the archive can be starved, not the join refused
- **Plan:** D4 Interleavings item 4: "Another join arrives while A waits behind J: it queues behind A's tuple lock, then refuses (A is not starved)". It is also implied by the Task 6 stop gate.
- **Evidence (PostgreSQL row-lock semantics, `heap_lock_tuple`, `README.tuplock`):**
  - A requester takes the heavyweight tuple lock (`LockTuple`), which is the FIFO arbitration, only when it must sleep on a conflicting holder.
  - J2's `FOR SHARE` finds `xmax` = J's share lock, which does not conflict. So `require_sleep = false`: J2 adds itself to the MultiXact and proceeds without touching the tuple-lock queue that A (the UPDATE) is waiting in.
  - When J commits, A re-checks `xmax`, finds J2, and waits again.
  - The README states the general rule: incoming share-lockers do `LockTuple` only "if there is any conflict".
- **Why it matters:**
  - Safety still holds. J2 also commits while the owner is ACTIVE, and the archive revokes after it. So "every join commits while the owner is ACTIVE" is true.
  - The stated mechanism is wrong. An implementer who writes the test that D4 describes (J holds, A queues, J2 arrives, expect J2 refused) gets J2 succeeding, and reads it as a broken gate (BLOCKED).
  - Liveness also changes. Under a steady stream of overlapping joins on one owner (a popular public link), the archive keeps re-waiting until `lock_timeout` (10 s, `application.yaml:12`). It then fails with a top-level `PessimisticLockingFailureException`. The residuals list does not name this.
- **Change:**
  - Rewrite item 4: "A join J2 that arrives while A waits behind J does not wait. Its share lock is compatible with J's, so it overtakes A, commits while the owner is ACTIVE, and A revokes after it. A waits until no join holds the share lock, and a continuous stream of overlapping joins can starve it to `lock_timeout`."
  - Add that to "Residuals (accepted)" and O-A2a-4.
  - Optionally pin it in Task 6: `joinArrivesWhileArchiveWaits_overtakes_joinsBeforeArchive`. J holds a redeem on an unlimited link, A queues (`awaitWaiters(1)`), and J2's redeem completes with a response before `release()`. After release, A succeeds and both memberships exist.
  - Keep the rest of D4 as written. Interleavings 1–3, the lock order, and the rejection of `FOR UPDATE`/`OPTIMISTIC_FORCE_INCREMENT` are right.

### DS-I3 — `resendInvitation` breaks the plan's own admin-path rule: lifecycle before archived, and an answer that can be false
- **Plan:** D2 "`resendInvitation`. Order: read → role → lifecycle → **gate**. The archived answer is `InvitationAlreadyRespondedError{currentStatus: REVOKED}` … so the union does not change". Task 3 resend bullet; Task 6 `archiveInFlight_resend_waitsThenAnswersRevoked`.
- **Evidence:**
  - `InvitationServiceImpl.java:232-249`: `requireReadableInvitationAndOwner` → `assertOwnerAdmin(SEND)` → `requireSentAndUnexpired` → rate limit → write.
  - The caller here is always an owner admin, who can read the owner, so naming it discloses nothing.
  - Every other admin path in D2 uses read → role → **archived** → validation/state with the aggregate's `*ArchivedError` and the owner id. That is A1's C2 step 4: `LeagueServiceImpl.java:180-183`, `GroupServiceImpl.java:155`.
  - `ResendInvitationResult` (`invitation.graphqls:506-513`) declares no archived member.
- **Why it matters:**
  1. **Client coherence.** An admin on an archived league gets `LeagueArchivedError` from "Send" and "Create link", but `InvitationAlreadyRespondedError{REVOKED}` from "Resend". A client that maps `*ArchivedError` to the PM's "This league is archived and isn't accepting new members" shows the wrong copy for one of the three buttons.
  2. **A false answer.** For the O-A2a-1 rows (owners archived before A2a, whose invitations stay `SENT`), resend answers `currentStatus: REVOKED` while the row and `League.invitations(status: SENT)` both say SENT. The plan accepts O-A2a-1 as "only the lists look stale". Here the error contradicts the list.
- **Change:**
  - `ResendInvitationResult` += `LeagueArchivedError | GroupArchivedError`.
  - Move the gate to read → role → **`ownerJoinGate.requireNotArchived`** → `requireSentAndUnexpired` → rate limit → write.
  - The controller maps the gate's exceptions with `invitation.getOwnerId()`: the admin can read the owner. The input is an invitation id, so record in D2 that resend echoes the owner id, as `InsufficientLeagueRoleError` does today.
  - Update:
    - the Task 3 unit test → `archived_throwsLeagueArchived_beforeLifecycle_noSave`;
    - Task 6's resend row → `LeagueArchivedError`;
    - the Task 7 counts → 17 `new *ArchivedError`, `lockIsArchived` unused (drop it from `OwnerJoinGate` if nothing else needs it);
    - D6's union list, and W1's grep.
  - If you keep the plan's choice, at least say in D2 why resend deviates from C2, and accept the false `REVOKED` for O-A2a-1 rows as a named residual.

---

## Minor

### DS-M1 — PO-A2a-7 contradicts PO-A2a-6, the table footer and the new error's doc; its stated reason is true
- **Plan:** PO-A2a-6 / PO-A2a-7 rows; "No path tells a caller who lacks a working token, invitation or admin role that the owner is archived" (after the who-gets-what table); the D6 doc for `InvitationOwnerArchivedError` ("a holder of a link that would otherwise still work").
- **Evidence:**
  - Neither `league` nor `casual_group` has an archive timestamp (`V1:1338-1363, 1461-1480`). The owner's `last_modified_date` is not a stable proxy for one.
  - The bulk revoke and an admin revoke write the same columns (`status`, `last_event_at`, `last_modified_*`).
  - So "telling them apart needs a column" is **true**. The disclosure is also bounded: one bit, recipient only, no id, and only within the invitation's 7-day TTL (`INVITATION_TTL`, `InvitationServiceImpl.java:82`; accept checks unexpired).
- **Why it matters:** The footer sentence is false under PO-A2a-7, and a reviewer of Task 4 will test against the wrong rule.
- **Change:**
  - Footer: "… except PO-A2a-7: the recipient of an admin-revoked, unexpired invitation on an archived owner."
  - Error doc: "Returned only to the invitation's recipient (for a SENT or REVOKED, unexpired invitation) or to a holder of a link that would otherwise still work."
  - Add "bounded by the 7-day TTL" to the PO-A2a-7 cost cell.

### DS-M2 — The "nothing written" integration assertions cannot catch a misplaced gate; D2's capped-link rationale is wrong
- **Plan:**
  - D2 Redeem: "The gate runs before the decrement, so a capped link never loses a use".
  - Review Focus 3: `redeem_cappedLink_archivedGroup_usesUnchanged_noRedemptionRow`.
  - The `…_noMembership` / `…_noInvitationRow` / `…_noLinkRow` integration names.
- **Evidence:**
  - Every refusal is an exception thrown out of a `@Transactional` service method. The controller catches it after the interceptor has rolled back: `LeagueController.java:233-241`, `InviteLinkController.java:136-152`.
  - A gate placed *after* the decrement or the insert still leaves `uses_remaining` and the rows unchanged.
- **Why it matters:** The integration tests pin "refused", not the order. Only the unit `InOrder`/`never()` tests pin the order (e.g. `archiveRevokedLink_throwsGroupArchived_beforeDecrement`). What actually requires before-the-decrement is D4's lock order (owner before `invite_link`), not use loss.
- **Change:**
  - Reword D2: "before the decrement, so the owner lock is taken before the link row lock (D4); a refusal rolls back anyway".
  - Point Review Focus 3 at the unit test.
  - Keep the integration asserts as end-to-end guards, but do not count them as the order pins.

### DS-M3 — The revocation marker rests on users never being deleted (not owners); make it a documented invariant
- **Plan:** D1 "Archive marker … the FK has no `ON DELETE`, and owners are never deleted (F12)"; D7.
- **Evidence:**
  - `invite_link.revoked_by_id BIGINT REFERENCES playground_user(id)` with no `ON DELETE` clause, which defaults to NO ACTION (`V1:1633`).
  - No user deletion exists in `src/main`.
  - The only writer is `revokeInviteLink`, which always sets `revokedById` (`InviteLinkServiceImpl.java:158-159`).
  - So `revokedAt != null && revokedById == null` is unused today ✓. Invitations have no marker (DS-M1).
- **Why it matters:** The marker is safe today for a different reason than the one the plan gives. A future account deletion, or GDPR anonymisation, that adds `ON DELETE SET NULL` or nulls the FK would silently turn an admin-revoked link into an "archive-revoked" one. Its holder would then get the archived preview (name, admins) on an archived owner, which is exactly the leak PO-A2a-6 forbids.
- **Change:**
  - Fix the reason: "no user is ever deleted; the FK is NO ACTION".
  - Add Javadoc on `InviteLink.revokedById` stating the invariant.
  - Add a Later item: "account deletion must not null `invite_link.revoked_by_id`; add `revoked_reason` to both `invitation` and `invite_link` at that V1 edit (with O-A2a-2)".

### DS-M4 — Backlog fidelity: A1's "group players" and two Rule-0 items are dropped or narrowed in Later
- **Plan:** Later 1–5 and "Also".
- **Evidence:**
  - A1 Later 3 lists "League children: … ; **group players**" (`plan-A1.md:448`). A2a's Later 1 freezes players "on archived leagues" only.
  - The group placeholder writes `createGroupPlaceholderPlayer`, `updateGroupPlaceholderPlayer`, `deleteGroupPlaceholderPlayer` and `removeGroupPlayer` (`G:group/group.graphqls` Mutation) appear nowhere.
  - A1's "Group Rule 0 across every group mutation" and the "League Rule 0 … `createScheduledGame(s)`" item are narrowed to "Rule 0 for direct adds".
- **Why it matters:** Adding a placeholder to an archived group is "grow", which PM's principle forbids, and the item disappears from the plan series.
- **Change:**
  - Add "group placeholder-player writes (4)" to A2b, or to a group line next to "Group future games".
  - Restore A1's two Rule-0 items verbatim in "Also".

### DS-M5 — `createLeague` vs `archiveOrganization` race: the same lock now closes it in one line
- **Plan:** D5; the brief says "every … creation path on an archived … organization is refused".
- **Evidence:**
  - `LeagueServiceImpl.java:115-118` checks `organization.getArchivedAt()` unlocked.
  - The `league` insert's FK takes `FOR KEY SHARE` on `organization`, which does not conflict with the archive's `FOR NO KEY UPDATE`.
  - A1 accepted this as "D8's create-vs-org-archive race" (`plan-A1.md:403`).
- **Why it matters:** After A2a every other org creation path is serialized. This one is not, although `lockArchivedForShare` and `saveAndFlush` on `archiveOrganization` both exist in the same PR. Low impact: a league created during the race is the same as one that pre-dated the archive (D5).
- **Change:** Either replace the unlocked check with `organizationRepository.lockArchivedForShare(id).orElse(false)` in Task 2 (+1 gate grep, +1 Task 6 row), or list it explicitly under "Accepted residuals" with A1's wording.

### DS-M6 — Missing negative tests for the predicates the plan introduces
- **Plan:** Tasks 4–5 test lists.
- **Change:** Add one test per predicate, each naming the production mutation it catches:
  - `archived_recipient_declined_throwsAlreadyRespondedDeclined_gateNeverCalled` (unit). Catches gating every unexpired status instead of `{SENT, REVOKED}`.
  - `redeem_exhaustedLink_archivedLeague_returnsInviteLinkExhaustedError` (integration). Catches the gate moved above the exhausted check. The table promises "exhausted → same", but only `resolveInvite` tests it.
  - `resolveInvite_archiveRevokedLink_pastExpiry_isNull` (unit). Catches the archived branch moved above the expiry check.
  - `accept_byToken_archivedGroup_returnsInvitationOwnerArchivedError` (integration). The token path resolves through `findByToken`, not `read`. It is undeliverable today but supported by the SDL.

### DS-M7 — Small inaccuracies a task implementer will trip on
- Task 5: `grep -rln "new InvitePreview(" src` finds **1** file (`InvitationServiceImpl.java`, both constructions at `:438` and `:459`), not 2. No test constructs `InvitePreview`, and no controller test covers the converter. Add `InvitationControllerGraphQlTest.resolveInvite_mapsOwnerArchived`, or note that only the integration test covers the new field's wiring.
- F18: `createInviteLinkToken` is **private** to `InvitationOwnerIntegrationTest` (`:274`). The new integration classes must copy it or move it to a shared fixture. Say which.
- Task 1 `archive_flushesOwnerBeforeRevokes` asserts `now`. The services have no `Clock`, so use an `ArgumentCaptor<Instant>` and assert that both revokes received the same instant.
- Task 1 JPQL: annotate parameters with `@Param` like the neighbours (`InvitationRepository.java:59-63`, `InviteLinkRepository.java:54-61`).
- Task 6 `GameRowLockGate.holding(...)`: if the holder's service call throws (e.g. a Cerbos denial from a mis-built principal), `hold()` waits 5 s and reports "row lock was not acquired" (`GameRowLockGate.java:96-112`). Have `hold()` fail fast when `holder.isDone()` and surface the cause.

### DS-M8 — A prior redeemer of an archive-revoked link gets `RedeemInviteLinkResponse{alreadyMember: true}` on a revoked link
- **Plan:** D2 Redeem order (`alreadyMember` before the gate); who-gets-what "prior redeemer → `alreadyMember` → same".
- **Evidence:** `InviteLinkServiceImpl.java:181-183` returns success with the link entity, whose `revokedAt` is now set. The check is "redeemed this link before", not "is a member", so it also fires for someone who redeemed and has since left.
- **Why it matters:** This is consistent with PO-A2a-6, because an active owner gives the same answer. But the plan silently decides that a former member opening an old link gets "success, already a member" rather than "archived", which is odd copy for a user who has left. It reveals nothing new.
- **Change:** No code change. Name it in PO-A2a-6's cell ("prior redeemers keep today's `alreadyMember: true`"), so the PR states it.

---

## Checks that passed

- **Error split (point 2).** The split is right.
  - Admins can read the owner, so they get `*ArchivedError{ownerId}`. Recipients and holders may not, so they get a type with no id: `requireReadableInvitationAndOwner`'s Javadoc (`InvitationServiceImpl.java:504-508`) is the established rule, and `InvitePreviewGraphQLDto` already omits `ownerId`.
  - The `InvitationOwner*` prefix matches `InvitationOwnerNotFoundError`, which already serves both invitations and links.
  - `ownerType: OwnerType!` is non-null and the recipient already knows it (`Invitation.ownerType`, `InvitePreview.ownerType`).
  - Using `forOwner(...)` fixed copy rather than `e.getMessage()` is required: `LeagueArchivedException`'s message embeds the id ("League 42 is archived").
  - Default class-name type resolution covers the new record. `SchemaConventionsTest.TypeResolution` will check it.
  - `AddLeagueMemberResult.LeagueArchivedError` becomes real. Promote, Demote, Remove and CreateSeason stay declared-but-unproduced and are correctly flagged.
- **`resolveInvite` (point 2).** Changing the **doc** rather than the behaviour is right. Today's code already contradicts the doc (`:565-571`, `:396-413`), the PM wants the specific message, and a valid-link holder already sees everything the flagged preview shows.
  - `ownerArchived: Boolean!` is additive and named consistently with `ownerName`/`ownerType`.
  - `status: REVOKED` duplicates the flag. That is acceptable defensively, and it is the truth for post-A2a links.
- **Disclosure (point 3).** No stranger can probe. Link and invitation tokens are 256-bit, and ids go through `read` → NotFound (`InvitationServiceImpl.java:497-501`). Expired, admin-revoked and used-up links keep today's answers in both redeem and resolve under D2/D3 as written. Accept and redeem carry no owner name or id.
- **Modulith (point 6).** Every change stays in `league` + SDL. `OwnerJoinGate` on repositories avoids the `InvitationOwnerReadGate → LeagueService` cycle (`InvitationOwnerReadGate.java` constructor), and so does injecting repositories rather than services into the archives.
- **Gate greps (point 6).** The before-numbers hold on `main`: 8 producers, 0 `for share`, 0 `saveAndFlush`, 0 `InvitationOwnerArchivedError`. The after-numbers add up if the file map holds (20 Java + 4 SDL modified, 2 created, 7 gate calls, 4 `forOwner(`). DS-I3 would change them to 17 producers and possibly 7 `requireNotArchived` calls with no `lockIsArchived`.
- **Client (point 7).** "Schema sync only, not lockstep" is correct.
  - `grep` over `W:src`, `W:__tests__` and `W:tests` finds no league, group or org invite, link, `resolveInvite`, accept, redeem or `add*Member` selection. The only hits are the game-invitation types (`src/lib/types/game-invitation.ts`, `src/app/[locale]/game/invitation-actions.ts`).
  - The one contract test (`__tests__/lib/graphql-fragments.test.ts:12-26`) selects `CreateInviteLinkResponse` + `errorFragment` + `authorizationErrorFragment` + `invalidInputErrorFragment`, all of which stay valid. `graphql-result.test.ts:49-65` uses a typename string only.
  - W1's `-A8`/`-A9` grep windows fit the unions after the additions: `SendInvitationsResult` will have 9 members.

---

## Verdict

**Approve with changes.** Apply DS-I1 (or record it as PO-A2a-9), DS-I2 and DS-I3 before Task 1 starts. Fold in the Minors, which are wording, tests and the backlog. Nothing here requires a migration, a Cerbos edit or a change to the module boundary.

## Product decisions missing from the PO table

- **PO-A2a-9 (DS-I1):** When an invitee opens a pending in-app invitation that the archive revoked, do they see "archived" (a read-side flag on `Invitation`) or the generic revoked copy, with "archived" only from a failed accept? Default per PM §1: archived.
- **(Optional, DS-M8):** A former member who redeemed a link and then left gets "already a member" (success) from that link on an archived owner, not "archived". Keep (default) or special-case.
