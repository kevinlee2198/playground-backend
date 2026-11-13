# Plan review: 0105 U4 + W-U4 and the 0104 N7 amendment (design seat)

Reviewed:
- `.claudedoc/0105-upload-hardening/plan-U4.md`
- the "Amended in U4 (0105 upload hardening, 2026-11-09)" blocks in `.claudedoc/0104-api-client-alignment/design.md`
- the superseded Task 3 in `.claudedoc/0104-api-client-alignment/plan-backend-B7-B8.md`

Checked against backend `main` @ `b82af4d8` (worktree `playground-backend-u4`) and client `main` @ `dab6859`. This was a read-only review: nothing was compiled or run. Every code claim below was checked by reading the code, the SDL, V1 and the Cerbos policies.

Rubric: `GQL` = `.claude/skills/graphql-best-practice/SKILL.md`; `SD` = its `references/schema-design.md`; `GSEC` = its `references/security.md`; `CERBOS` = `cerbos-patterns`; `SEC-B` = `springboot-security`. `C1`-`C12` and `N7` = 0104 `design.md` §2 / §3. Path prefixes are the plan's (`J:`, `T:`, `G:`, `V1:`, `P:`, `W:`).

**Severity.**
- Critical: as written, the plan cannot go green, or it ships a defect that no gate catches.
- Important: the plan text is wrong or incomplete, and the result is a red commit, a likely user-visible regression, a wrong input to a PO decision, or a claim that does not hold.
- Minor: polish, or a residual risk worth recording.

## Verdict: APPROVE WITH CHANGES

The design holds:
- The API shape follows GQL/SD and the U1–U3 union conventions. The three `@oneOf` arms, `logo: Resource` on four types, and the union additions are all correct.
- The guard order (load → read → `*:update` → not archived) is C2-exact, and running it again at confirm does close the lost-role window. The role memo is per request: a fresh principal per HTTP request, and `withEmptyAttributes()` per WebSocket operation (`AuthenticationGraphQlInterceptor.java:61`).
- D8's lock order is deadlock-free, and `existsById` is the right re-check.
- `Owner.logo` really needs no resolver of its own. Every `Owner` value is a `LeagueGraphQLDto` or `GroupGraphQLDto` (`InvitationFieldController.resolveOwners`, `:99-127`), so the `League.logo` and `Group.logo` batch loaders serve it.
- The merge order is safe: nothing in the client selects or sends anything U4 changes.

No finding reopens a ratified decision. I1 corrects the inputs to a PO decision, I2 changes one error branch, I3 rewords one C-rule, and I4 makes two race tests able to fail.

| Severity | Count |
|---|---|
| Critical | 0 |
| Important | 4 |
| Minor | 13 |

---

## Findings

### Important

**I1. PO-U4-1 gives the PO a false premise and an inflated cost. Also, only half of it is a PO question.**

The plan's "No" cell says "Only an operator (system role) can remove one". That is false:
- No GraphQL caller ever has the system role. `SecurityUtil.getSystemUser()` is internal-only.
- `LeaguePermissionContext.buildPrincipal` hard-codes `.roles(Set.of("user"))` (`:80-84`). The `system` rules in `P:league.yaml:10-14`, `P:group.yaml` and `P:organization.yaml` are therefore never reached through the guard.
- D3's archived check runs after every allow, whatever the role.

So with the default, nobody can take a logo off an archived entity, short of a hand-edited row plus an S3 delete. Archived entities stay readable, and no unarchive or hard delete exists. A PUBLIC archived league with an abusive logo would serve it publicly, forever.

The "Allow remove only" cost is also wrong. It says "the guard needs an action parameter, which the review removed (§4.3). That is about 15 lines plus tests." No SPI change is needed. A guard returns `Unavailable` only after load, read and `*:update` have all passed (D3 steps 1–3). So `deleteResource` can treat `Unavailable` as permission: one switch arm in its own `authorizeTarget` call, plus one test. No purpose that `deleteResource` serves produces another `Unavailable` code: profile pictures never return it, and game and chat rows are refused at D8 step 2.

What is a PO question here and what is not:
- **Not a PO call:** freezing set and replace. The review fixes "not archived" in the U4 guard order (§4.3, §5 "an archived league is refused"), and the SDL already calls `ARCHIVED` a "terminal write-freeze".
- **A real PO call:** whether removal of an archived entity's logo is allowed. That is a takedown question, not a data edit.

Plan change:
- Reword PO-U4-1 to: "Can an admin remove (not set or replace) the logo of an archived league, group or organization?"
- Fix the cost cells:
  - **No:** no one can remove it without a manual DB and S3 edit.
  - **Yes:** `deleteResource` maps `Unavailable` to proceed, one arm, plus one integration test (`archivedLeague_admin_removesLogo`).
- My recommended default is **Yes, removal allowed** (the takedown argument). If the PO keeps "No", the plan as written stands, and `archivedLeague_deleteLogo_returnsTargetArchived_rowStays` pins it.
- Move "set and replace are frozen" out of the PO table into D4 as spec.

**I2. D7: a stranger deleting a profile picture gets `ResourceNotFoundError`. The target is readable, so under C2 step 3 the answer is `UploadNotPermittedError`. The cited precedent does not apply.**

C2 says that not-found and *unreadable* collapse to not-found (step 2), and that a readable target with a refused action gets the typed authorization error (step 3).
- A PERMANENT profile picture is readable. `P:resource_metadata.yaml` allows `read` to every user (unless blocked) and to anonymous callers, and `User.profilePicture { id }` hands the id to anyone.
- Ruling U1-R1, which D7 cites, concerns **pending** rows at confirm. Those are visible only to their uploader, so step 2 applies there. It does not apply here.
- The plan's own logo path gives the C2-correct answer for the same situation. A non-admin deleting a PUBLIC league's logo gets `UploadNotPermittedError` (Task 4 `nonAdminMember_deleteLogo_…`). The same mutation would then answer two readable-but-forbidden cases differently.

The cause is `UserProfilePictureUploadGuard.check` (`J:resource/service/impl/UserProfilePictureUploadGuard.java:20-24`), which returns `NotFound` for any other user's id. That was harmless while the guard ran only at request time, where `ResourceController.toRequest` always targets the caller. D7 now makes it decide `deleteResource`.

The guard also logs nothing. A stranger's profile-picture delete would be the one mutation denial in U4 that goes unlogged (C2 "log mutation denials"). Today it is logged as a top-level FORBIDDEN.

Plan change (Task 3):
- `UserProfilePictureUploadGuard` returns `Denied` for `!targetId.equals(principal.id())`, with one WARN `authz_denied principalId={} kind=user id={} action=UPDATE outcome=DENIED`. That branch is unreachable at `requestUpload` (the API always targets the caller) and at `confirmUpload` (the uploader check runs first, and a profile row's owner is its uploader), so only `deleteResource` changes.
- Rename `nonOwner_deleteProfilePicture_returnsResourceNotFoundError_rowStays` to `…_returnsUploadNotPermittedError_rowStays`. Update its migrated selection, which today selects only `... on DeleteResourceResponse { id }` (`ResourceConfirmIntegrationTest.java:371-377`), to include `__typename`.
- Update D7's mapping text and the D13 row ("top-level FORBIDDEN → `UploadNotPermittedError`"), and adjust `UserProfilePictureUploadGuard`'s Javadoc.
- If you prefer to keep not-found, record it in D7 as a deliberate C2 deviation, and say why a resource-id oracle matters more than C2 here. Do not cite U1-R1 as precedent.

Not weakened by D7 (verified):
- The Cerbos `delete` rule compared the resource `owner` attribute, which is `createdBy` (`ResourceServiceImpl.resourceOwnerEnricher`, `:400-404`). The guard compares `ownerEntityId`. For a profile row the two are equal, because `toRequest` sets `targetId = principal.id()`.
- The only other allow in that policy is the `system` role. No GraphQL caller has it.
- The blocked-user condition is on `read`, not on `delete`.

So moving delete to the guard drops no access anyone had.

**I3. The C5 amendment ("a file reference has no input id") is broader than the decision, and false against the current API.**

`design.md:95` now says: "a file reference has no input id. `logo` is written through the upload API and resolved by owner." But the API already has file-reference inputs, and they stay:
- `ConfirmUploadInput.resourceId`
- `ConfirmGameMediaUploadInput.resourceId`
- `DeleteResourceInput.resourceId`
- `sendChatMessage`'s `resourceId`

C-rules are normative, and later designs check against them. Read literally, this one would forbid those inputs, or a future `setLeagueBanner(resourceId)` designed with an ownership check.

What N7 decided is narrower. An owner's single-file slot is not a writable pointer on the owner's create and update inputs (S10).

Plan change: replace the C5 amendment line with:

> **Amended in U4 (0105 upload hardening, 2026-11-09):** an owner's single-file slot (a logo) is not an id on the owner's create or update input. It is written through the upload API's context (`requestUpload` → `confirmUpload`, removed by `deleteResource`) and resolved by owner. Inputs that act on an upload itself keep `resourceId: ID!`. Why: 0105 review S10 (N7 amendment).

That sentence also carries the S10 citation into C5 itself, which the review asked for ("C-series traceability", §3.4).

**I4. Tasks 3 and 5: the remove-vs-replace race tests accept either winner, so neither branch they exist to pin is guaranteed to run. Double-click "Remove", which D8 names, has no test. Task 3's RED prediction is also wrong.**

As written (Task 3 `removeDuringReplace_neverTopLevelError_newPictureIsCurrent`), both threads queue on the held slot, `gate.awaitWaiters(2)` returns, and the gate releases. The assertions accept `DeleteResourceResponse` or `ResourceNotFoundError`.

PostgreSQL grants queued conflicting lock requests in FIFO order. Whichever thread queues first wins every run, which depends on thread start order, not on the code. Two consequences:
- If the replace always wins, the delete-wins path (the replace's `findBy…PERMANENT` seeing the delete's commit) is never exercised.
- If the delete always wins, the `existsById == false` path is never exercised against a real commit.

The unit test `rowReplacedWhileWaitingOnTheSlot_…` mocks `existsById`, so it cannot prove the READ COMMITTED claim D8 depends on.

D8 also says "a top-level 0-row error under a double-click on 'Remove'. The race test in Task 3 pins it." It does not. The race test pits remove against replace. Two concurrent `deleteResource(P)` calls are the more common case, and they take the same `existsById` branch.

The Task 3 Step 2 prediction ("fails with a top-level error, or flakes") is also wrong. On `main`, `deleteResource` takes no slot, so only the confirm ever waits. `awaitWaiters(2)` then times out (`GameRowLockGate.java:114-120`, Awaitility `atMost(TIMEOUT)`), and the delete has already committed. It is RED, but for a different reason than stated.

Plan change (Task 3; mirror the first two in Task 5 for `LEAGUE_LOGO` with two admins):
- Split the race into two ordered tests. Submit the first thread, `awaitWaiters(1)`, submit the second, `awaitWaiters(2)`, release.
  - `replaceQueuedFirst_removeIsResourceNotFound_newIsCurrent`: confirm first. Expect `ConfirmUploadResponse`, then `ResourceNotFoundError` (no top-level errors). PERMANENT rows == [A]. `deleteObject(P)` once, from the replace.
  - `removeQueuedFirst_removeSucceeds_replaceStillPromotes`: delete first. Expect `DeleteResourceResponse`, then `ConfirmUploadResponse`. PERMANENT rows == [A]. `deleteObject(P)` once, from the delete.
- Add `doubleRemove_secondIsResourceNotFound_noTopLevelError`: two deletes of P queued on the held slot. Expect one `DeleteResourceResponse` and one `ResourceNotFoundError`, no top-level errors, and `deleteObject(P)` exactly once.
- Fix Step 2's expectation: on `main`, `awaitWaiters(2)` times out because `deleteResource` never waits on the slot.
- Keep the "run 5 times" step for each.

### Minor

**M1. The B7 plan amendment is partial.** Only Task 3 and Review Focus 5 carry "Superseded". These still describe the pointer model or `Owner.logo` in B7 with no marker:
- `plan-backend-B7-B8.md:23`: C5/N7, "inputs keep `xxxId: ID`"
- `:26`: `Owner { id name slug logo }`
- Task 4 `:175`: "Consumes: Task 3 (`logo` on League/Group)"
- `:183-184`: `Owner` SDL with `logo`
- `:195`: the test selects `logo { id }`
- `:610`: spec-reading note 4, the `findPermanentByIds` rationale

In `design.md`, `:497` (the SDL comment `# + logo: Resource with N7 (same PR, B7)`) is covered by the block at `:505`, but `:1258` (the gql-12 traceability row, "`logo` with N7") is not.

Change: add one line under the B7 plan's header: "Every `logo` / `logoResourceId` / `findPermanentByIds` reference in this plan is superseded by 0105 U4 (N7 amendment)". Add a pointer at `design.md:1258`.

**M2. The R0 citation points at an untracked file.** The superseded note cites `.superpowers/sdd/plan-backend-B7-B8/progress.md`. `.superpowers/sdd/.gitignore` is `*`, so the file is not in the repo, and it is absent from this worktree. Once the docs are committed, the citation cannot be resolved.

Change: quote the ruling inline in both the N7 amendment and the B7 note: "Ruling R0 (B7, user): 'adjust the existing file upload API'. `logo` and `Owner.logo` are out of B7; logos become upload contexts resolved by owner."

**M3. Two spec deviations are not recorded as deviations.**
- (a) Review §3.2 says "keep `InvalidInputError` out of `ConfirmUploadResult`", in the `WRONG_UPLOAD_CONTEXT` row. D5/D6 add it back for `TARGET_ARCHIVED`. That is justified: the resource module has no domain lifecycle type, and §3.2 itself prefers `field: null` for lifecycle. But D5 should say it reverses that sentence, and why.
- (b) Review §5 says "W-U4: the logo UI". The plan makes W-U4 a schema sync and moves the UI to C4+. That is right, since no league, group or organization screen exists. Record it as a D-entry with that reason, rather than only in W-U4's Goal.

**M4. Task 4 `LogoUploadGuardTest.leagueResource_carriesOrganizationId` cannot be written against a mocked `LeaguePermissionContext`.** A Mockito mock returns `null` from `leagueResource(league)`, so the captor sees `null`, or the test ends up asserting the mock's stub. The group and organization attribute builders are private to the guard, and only the integration tests cover them.

Change: build the guard with a real `LeaguePermissionContext` over mocked `PermissionService`, `LeaguePrincipalAttributes` and `LeagueRepository`, and capture the `PermissionActionsOnResource` passed to `permissionService.hasPermission`. Assert `leagueId`/`organizationId`/`leagueVisibility` for the league, `groupId` for the group, and `organizationId` for the organization, with kinds `league`/`group`/`organization`. That pins the attribute keys the derived roles match on.

**M5. Task 3's unit `setUp` lacks an owner.** `ResourceServiceImplDeleteTest` builds `row` without `ownerEntityId` (`:101-105`), and no `OWNER` constant exists. `single_inOrder_…` expects `lockOwnerSlot("USER_PROFILE_PICTURE:" + OWNER)`, and `authorizesThroughTheGuard…` expects `check(USER_PROFILE_PICTURE, OWNER, principal)`. Without an owner, both would assert `…:null`.

Change: add `OWNER = principal.id()` and `row.setOwnerEntityId(OWNER)` to the Task 3 setUp migration.

**M6. Review Focus 1's tests do not demote anyone.** `uploaderNoLongerAdmin_confirm_…` seeds a pending row for a member who never was an admin, and `uploaderLeftGroup_…` seeds one for a non-member. Because the role memo is per request (verified above), this is equivalent coverage today. But nothing pins "no cross-request role cache", which is the property the D6 re-check relies on.

Change: in one of the two, run the real sequence: admin `requestUpload` → demote through the API (or `leaveGroup`) → `confirmUpload`. Otherwise, rename the tests to `nonAdminsPendingRow_confirm_…`.

**M7. The identical-answer property at delete has no equality assertion.** `nonMember_deleteGroupLogo_returnsResourceNotFoundError` checks the type only.

Change: also delete an unknown resource id, and assert that the two `deleteResource` maps are equal apart from the id echoed in `message`. This is the request-time `unknownAndUnreadableTargets_…` pattern applied to delete. `ResourceNotFoundException`'s message embeds the id, so compare `__typename` plus the message with the id stripped.

**M8. D4: the leagues of an archived organization stay writable.** `archiveOrganization` sets `archivedAt` and publishes `OrganizationArchivedEvent`, which has no listener (`OrganizationServiceImpl.java:134-147`). Its leagues stay ACTIVE, so their logos remain changeable by league admins, while the org's own logo is frozen. That is consistent with how leagues behave today, but D4 should say so, so that no reviewer reads it as a gap.

**M9. Interim union members that cannot be produced (C6).**
- After Task 2, `ConfirmUploadResult` declares `UploadTargetNotFoundError`, `UploadNotPermittedError` and `InvalidInputError`. No purpose can produce them until Task 4: the profile guard cannot be reached past the uploader check.
- After Task 3, `DeleteResourceResult` likewise declares `InvalidInputError` before anything can produce it.
- Task 3's `deleteResource` doc already says "an archived target InvalidInputError…", and Task 4 then edits the same `schema.graphqls:718` line again.

This is fine at the PR boundary. Two changes:
- Have Task 3 write the final `deleteResource` doc once, including "For profile pictures and logos", so that Task 4 does not edit the same sentence twice.
- In the self-review, note that C6 holds at the PR boundary, not per commit.

**M10. O5 can be one Cerbos call now.** The guard calls `isAllowed` twice (READ, then UPDATE) while the pending row is locked. C3 already sets the pattern of every action for a resource in one `PermissionActionsOnResource` through `isAllowedMany` (`LeaguePermissionContext.java:171-177`). One call returns both verdicts, and the guard still decides and logs in C2 order. It is about the same amount of code and halves the round-trips under the lock. Take it in Task 4, or leave O5 as is.

**M11. The Later-PRs selection is longer than needed.** "select `logo { ... on ImageResource { downloadUrl } }`": `downloadUrl` is on the `Resource` interface (`G:resource.graphqls`), so `logo { downloadUrl }` is enough. The fragment is only needed for `width`/`height`/`thumbnailUrl`. Keeping `logo: Resource`, not `ImageResource`, is right: it matches `User.profilePicture: Resource` and the ratified C6 client mapping.

**M12. `downloadUrl` reads the database once per resource, and U4 multiplies that.** `imageResourceDownloadUrl` calls `generateDownloadUrl(id)`, which re-loads the row (`ResourceServiceImpl.java:219-233`). A list of N leagues with logos makes N extra queries, plus more through `Owner`. If a replace commits between the batch and the URL, the non-null `downloadUrl` throws `ResourceNotFoundException`: `logo` becomes null, and a top-level error appears. This is pre-existing for avatars and acceptable for U4, which has no UI. Add to Later: "presign from the DTO's key and MIME type (no reload), or a batch."

**M13. `filename` is public on a logo.** `Resource.filename` publishes the admin's sanitized upload filename on every PUBLIC league. Profile pictures do the same today. A one-line "Later" item is enough: "single-purpose files could expose a neutral display name (`logo.png`)".

---

## API shape (focus 1)

| Item | Rule | Assessment |
|---|---|---|
| `leagueLogo` / `groupLogo` / `organizationLogo` arms, `*LogoUploadContextInput { <x>Id: ID! }` | GQL `@oneOf`, SD "Input types", review §3.1 | **Agree.** Separate arms are right, because `Organization` is not an `Owner`. The names match `gameMedia`/`chatMedia`. The `…Input` suffix is enforced by `uploadContextInputsEndInInput`, which covers the new arms with no edit. The arm docs state the format, the limit, the role and the confirm/delete path. |
| `logo: Resource` on League, Group, Organization, `Owner` | C5, C6 ("Null when …"), C8, SD:232-239 | **Agree.** Nullable, with "Null when no logo is set." It matches `User.profilePicture: Resource`. Adding it to `Owner` in the same commit as both implementers (Task 5) keeps the interface valid. C4 is unaffected: `logo` is `Resource`-typed and hangs off an already-gated parent. |
| `ConfirmUploadResult` += `UploadTargetNotFoundError`, `UploadNotPermittedError`, `InvalidInputError` | C1 (Error member), C6 (producible), review §3.2, U2 D6 | **Agree**, all producible for logos. Record the §3.2 reversal (M3a). |
| `DeleteResourceResult` += `UploadNotPermittedError`, `InvalidInputError`; no `UploadTargetNotFoundError` | C1, C2, review §3.2 | **Agree.** The caller named a resource, so an unreadable owner is `ResourceNotFoundError`. The profile-picture branch should be `Denied` (I2). |
| `TARGET_ARCHIVED` as `InvalidInputError(field: null, code)` | C1 as broadened at `G:errors.graphqls:12` ("…and target-state rules"), review §3.2 "`field: null`" | **Agree.** `InvalidInputError.field` is already nullable and documented as such in C6. D5's `UploadTargetUnavailableException` route keeps the advice NPE (O4) unreachable. |
| `deleteResource` vs `removeLeagueLogo` ×3 | SD "one input per mutation", review §3.2/§3.4 | **Agree** (D2). It is one path with one guard, and D8 step 2 already restricts it to generic purposes. |
| SDL docs | SD:238 | **Good.** `requestUpload`, `confirmUpload` and `deleteResource` name every new answer. `UploadTargetNotFoundError` gains the confirm-time echo rule, and `UploadNotPermittedError` its new span. One overlap to fold (M9). |
| `logoResourceId` removed, not deprecated | gql-16, D1 | **Agree.** There is no consumer (verified: no hits in `W:src`, `W:__tests__` or `W:tests`, and none in `src/test`). |

## Security and authorization order (focus 2)

- **Guard order.** load (`findById`) → `READ` (NotFound) → `UPDATE` (Denied) → archived (Unavailable). This is C2 steps 1–4, and it uses `LeaguePermissionContext.isAllowed` with the right resources:
  - `leagueResource(league)` carries `leagueId`, `organizationId` and `leagueVisibility` (`:250-266`), so org admins match `league_admin` and UNLISTED reads work.
  - Group and organization use `groupId` / `organizationId`, matching `GroupServiceImpl.attrsFor` (`:313`) and `OrganizationServiceImpl.ownerAttrs` (`:320`).

  The plan correctly needs no Cerbos edit.
- **Confirm re-check.** It closes the lost-role window. The memo lives on the principal, which is new per HTTP request and emptied per WebSocket operation. The re-check runs after the uploader check (a stranger learns nothing) and before S3 (C2: authorize before I/O). The residual is that a demotion committing during the ≤6 s verify, after the guard ran, is not seen. That is ordinary TOCTOU; record it in D6 in one line.
- **Delete through the guard.** It weakens nothing for profile pictures (I2, last paragraph). It strengthens logos: any `*:update` holder can remove, per PO-4. The now-dead `resource_metadata:delete` rule is left for O3, which is fine.
- **A non-owner's delete answer.** `ResourceNotFoundError` is right for an unreadable owner (a group non-member, a stranger on an UNLISTED league). For a readable target it should be `UploadNotPermittedError`, as it already is for logos. Profile pictures should match (I2).
- **"A stranger gets the same answer for private and unknown."**
  - At request: kept, and pinned (`unknownAndUnreadableTargets_returnIdenticalErrors`; `UploadTargetNotFoundException`'s message is constant).
  - At confirm: unreachable for a stranger (uploader check first).
  - At delete: kept (unknown, pending, game, chat and unreadable-owner ids all give the same `ResourceNotFoundException`), but not pinned (M7).
  - An archived org answers a stranger with `UploadNotPermittedError`, not not-found. That is correct, because `P:organization.yaml:19-25` makes orgs publicly readable (O1).
- **S10 closed.** A logo row can exist only through `requestUpload` with the guard on its own `owner_entity_id`. `logo` resolves only `(purpose, owner_entity_id)` PERMANENT rows, so no admin can point a logo at another resource. `noTableKeepsALogoResourceIdColumn` pins the DB side, and `noTypeOrInputDeclaresLogoResourceId` the SDL side.

## Correctness (focus 3)

- **`confirmUpload` for every `confirmedGenerically()` purpose (D6).**
  - The private `lockPending(id, Predicate, principal)` keeps `lockPendingUpload`'s public signature for core (`GameMediaServiceImpl.java:162`) and notification (`ChatMessageServiceImpl.java:246`).
  - The old `expectedOwnerEntityId = principal.id()` check is subsumed: a profile row's owner is its uploader.
  - Task 6's grep (`USER_PROFILE_PICTURE` absent from `ResourceServiceImpl`) is achievable: the only hit is `:140`.
- **D7 final-owner rule for logos.** `verifyAndPromote(pending, null)` makes the owner `pending.getOwnerEntityId()`, which is the league, group or org id. The slot key, the index and `getCurrentByOwners` all key on it. Replace is uploader-agnostic (`replaceCurrent`, `:207-217`), so a second admin's confirm replaces the first admin's logo (D12). Correct.
- **D8 delete path.**
  - *Primitive.* `existsById` is right. `SimpleJpaRepository.existsById` issues a JPQL count, and under READ COMMITTED each statement takes a fresh snapshot, so it sees a replace that committed while this transaction waited on the slot. `findById` would return the managed instance from step 1 without a query. A `findWithLock…(id, PERMANENT)` would also work, but adds a row lock the slot already makes unnecessary.
  - *Deadlock argument.* It is sound:
    - Delete takes slot → P's row lock (at the flush of `delete(row)`).
    - Replace takes pending row → slot → P (bulk delete).
    - Cleanup locks only REQUESTED rows (`findWithLockByResourceStatusAndCreatedDateBefore(REQUESTED, …)`, `:341`).
    - `deleteForOwningModule` touches only game media.
    - Nothing references a logo or avatar row by FK (only `game_media.resource_id`, V1:1083).

    No cycle is possible. Taking the slot after authorization is right (a stranger never makes the owner's replace wait).
  - *Test gap.* The ordered race tests and the double-remove case are missing (I4).
- **Read side.**
  - `getCurrentByOwners` (`:315-331`) returns a `HashMap`, rejects non-single purposes, and short-circuits an empty set.
  - The three DTOs are classes with no `equals`/`hashCode` (verified), so batch keys are identity-keyed. That makes them safe under subscription pushes (C3) and correct when the same league appears both directly and as an `Owner`.
  - Every `@SchemaMapping`/`@BatchMapping` on League, Group and Organization already takes `LeagueGraphQLDto`/`GroupGraphQLDto`/`OrganizationGraphQLDto`, so the typed `List<…>` parameters cannot `ClassCastException`.
  - `Owner.logo` needs no resolver. graphql-java resolves the interface field on the runtime type (C9 → `League`/`Group`), so the field's data fetcher, and its DataLoader, are `League.logo`/`Group.logo`.
- **Module edges.** `"resource :: dto"` resolves: notification already uses it (`notification/package-info.java:18`). `resource → league` does not exist, so there is no cycle. `LogoUploadGuard`'s dependencies reach only repositories (`LeaguePrincipalAttributes` is a loader interface), so there is no bean cycle back to `ResourceService`.

## Gaps (focus 4)

- **Spec coverage.** Every §5 U4 test and every §3.4 row maps to a task. I found no requirement without a task. The one spec deviation (no logo UI in W-U4) needs recording (M3b).
- **Tests that cannot fail.** The two race tests can pass without ever exercising the branch they are named for (I4). `leagueResource_carriesOrganizationId` cannot be written against a mock (M4). Every other new test has a stated RED that holds, apart from Task 3's prediction (I4).
- **Interfaces that disagree between tasks.**
  - Task 3 and Task 4 both rewrite `schema.graphqls:718` (M9).
  - Task 3's setUp lacks the owner that its own InOrder assertion uses (M5).
  - Everything else is consistent: `authorizeTarget`'s `Supplier` is shared by Tasks 2 and 3, and `targetUnavailable` likewise. The six request-record signatures match the current records minus `logoResourceId` (verified). `UploadContextInputGraphQLDto` gains trailing components.
- **Client section.** It is complete for a schema sync:
  - The unmodified client's `confirmUpload` and `deleteResource` selections carry `errorFragment`, and `extractMutationResult` treats any `__typename` generically (`W:src/lib/graphql-result.ts:45-58`). No new member breaks it.
  - The new `deleteResource` contract test is correctly labelled a guard.
  - If I2 is taken, add "a non-owner's `deleteResource` returns `UploadNotPermittedError`" to the W-U4 table. It is unreachable for the client, which deletes only the viewer's own current picture (`W:src/components/profile/profile-avatar.tsx:152`).

## PO decisions (focus 5)

| # | Is it a PO call? | Default right? | Change |
|---|---|---|---|
| PO-U4-1 | Half. Freezing set and replace is spec. Removal on an archived entity is a real PO (takedown) question | The cost text is wrong (I1) | Reword to removal only. Recommend **allow removal**, at one switch arm |
| PO-U4-2 | No. It is PO-U3-4 applied to logos | Yes | List it as "inherits PO-U3-4" in the PR. No question needed |
| PO-U4-3 | Yes (UX: a create form cannot attach a logo in one step) | Yes | None |
| PO-U4-4 | Yes (copy) | Fine. It matches the tone of `TARGET_READ_ONLY` | None |

No D-entry hides a PO call:
- D7's "any `*:update` holder may remove another admin's logo" follows from PO-4.
- D12 (only the uploader confirms) is a security rule, not product.
- I2's profile-picture answer is an API-shape rule (C2), not product.

**Pre-existing issues: pull neither into U4.**
- **O2 (`update*` ignores the archived freeze).** Fixing it needs a lifecycle member on three update result unions, a client copy path, and arguably its own PO question (may an archived league still be renamed?). It is unrelated to uploads. The logo being stricter than the name is harmless. Keep it in Later and in the PR's "flagged" list.
- **O1 (`resolveByIdOrSlug` hides archived orgs, contrary to the SDL).** Changing it alters a discovery-facing read that the client's organization pages use, so it deserves its own chore with a client check. U4 only needs to avoid depending on it. No U4 test reads an archived org's logo through `organization(idOrSlug)`. Keep it that way, and note it in Task 4 or 5 so a reviewer does not add one.
- **O4 (advice NPE).** D5 routes around it, and Task 6 greps it shut. Leaving it for a common chore is fine.

## The N7 amendment (document 1)

- **Traceability: good.** The N7 block cites review S10 with the attack sentence. It names what it replaces ("Inputs keep `logoResourceId`", "reuse the `User.profilePicture` loader") and points to `plan-U4.md`. Every touched C-rule has a one-line pointer back to it. Two gaps: R0's citation is untracked (M2), and C5's line should carry S10 itself (I3).
- **Consistency with C5/C6/C8: good, with one fix.**
  - C6's client-mapping list already has `League/Group/Organization.logo: Resource | null`, and U4's SDL matches it.
  - C8's `Owner` rule (`logo` joins the interface in the PR that adds `logo` to both implementers) is honoured by Task 5, so the C8 pointer only changes the PR name. Correct.
  - The `Owner` SDL note at `:505` and the §4 row note at `:1387` are accurate: B7 shipped `Owner { id name slug }` (`G:league-common.graphqls:59-63`, verified).
  - C5's wording is the one fix (I3).
- **Completeness.** The `design.md` sweep misses `:1258`. The B7 plan's sweep misses six references (M1).
