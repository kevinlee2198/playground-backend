# Upload policy design: adversarial review

Reviewer role: backend `design` agent (principal engineer), reviewing it adversarially. Reviewed `upload-policy-research.md` against backend `main` @ `d3507e4d`. This was read-only: Gradle and Docker were not run, so every runtime claim below comes from reading the code, not from executing it.

Path prefixes:
- `J:` = `playground-backend/src/main/java/com/wilton/playground/`
- `G:` = `src/main/resources/graphql/`
- `P:` = `cerbos/policies/`
- `W:` = `playground-web-client/src/`

Skill citations:
- `GQL` = `.claude/skills/graphql-best-practice/SKILL.md`
- `SD` / `RES` / `SEC` = its `references/schema-design.md` / `resolvers.md` / `security.md`
- `C1`–`C12`, `N7` = `.claudedoc/0104-api-client-alignment/design.md` §2 / §3

---

## 1. Verdict

**The design is sound but needs changes.** The audit is accurate and finds real problems. Fixing authorization first is the right call. The overall direction holds up:
- per-purpose policy in code
- an owning-module guard SPI
- write-once presigned PUT
- confirm-time sniffing
- owner-resolved logos instead of a `logoResourceId` pointer
- deleting LOCAL storage

Five things have to change before implementation:

1. **The transaction model is broken today, and the design copies it.**
   - `confirmUpload` and `confirmGameMediaUpload` are `@Transactional` at controller level. They catch `RuntimeException`s thrown by inner `@Transactional` service proxies.
   - The inner interceptor marks the shared transaction rollback-only. The outer commit then throws `UnexpectedRollbackException`.
   - So every typed error on these two paths is unreachable in a real request. The `@GraphQlTest` suites only pass because the services are mocks.
   - The design adds about six more typed errors to the same paths and keeps controller-level transactions (§3.5 "acceptable at this scale"). Every one of those errors would turn into INTERNAL_ERROR.
2. **The SPI is over-built and in the wrong package.** Its three `UploadAction`s, the `ConfirmPath` enum and the new `spi` named interface add nothing. The repo already has an SPI convention, `GameFinalizationHook` / `GameGroupAccessLookup`: the interface lives in the upstream module's `service` named interface.
3. **The PR split pairs the wrong things.**
   - Write-once (signed `If-None-Match`) without verification, or verification without write-once, are each half a fix. They belong in one PR, gated by the presign unit test.
   - U1 can and should change no SDL in a breaking way, edit no V1 and need no client change.
4. **Verification is stricter than it needs to be, so it will reject legitimate files without making anything safer.**
   - Same-category substitution rejects (PNG declared, JPEG sent) and the filename-extension rule add no security once the key is server-generated and serving uses the detected type. They only add false rejects.
   - Two `UploadRejectionReason` values describe states the service cannot produce.
5. **Several union members are wrong or missing.**
   - `ConfirmGameMediaUploadResult` needs `GameNotInProgressError`.
   - `ConfirmUploadResult` needs `UploadTargetNotFoundError`.
   - `SendChatMessageResult` currently labels a missing resource as `ChatRoomNotFoundError(chatRoomId = <resourceId>)`.
   - `deleteResource` has to be limited to generically confirmed purposes.

The report also misses two holes:
- `requestUpload` has no rate limit. Every URL it mints is good for a 5 GB PUT.
- Two concurrent confirms or sends of the same `resourceId` race, because nothing locks the row.

---

## 2. Security claims verified

| # | Claim | Verdict | Severity | Evidence / correction |
|---|---|---|---|---|
| S1 | `createGameMediaForUpload` skips game-media authz and status checks | **Confirmed** | **High** | `J:core/service/impl/GameMediaServiceImpl.java:148-164`: only `findGameOrThrow` runs, with no `authorizeCreateAction` (`:366-378`), no `validateGameStatusForMedia` (`:350-356`) and no `game:read`. Compare `addGameMediaLink` (`:118-121`). `confirmGameMediaUpload` takes `gameId = resourceMetadata.getOwnerEntityId()` straight from the client-chosen context (`J:core/controller/GameMediaController.java:298-300`). Any authenticated user can attach arbitrary bytes, with an arbitrary declared Content-Type, to any game: private, CANCELLED, FINALIZED or nonexistent (a nonexistent one becomes a PERMANENT orphan). S2 makes it worse: the game owner cannot remove the result. |
| S2 | Game owner/editor cannot delete someone else's uploaded media | **Confirmed** | Medium (amplifies S1) | `deleteGameMedia` checks `game_media:delete` (`P:game_media.yaml:55-61` allows owner/editor), then `resourceService.deleteResource(id, principal)` (`GameMediaServiceImpl.java:178`). That re-checks `resource_metadata:delete`, where owner means the uploader (`P:resource_metadata.yaml:31-39`). The result is FORBIDDEN plus a rollback. Note that `game_media.resource_id` is `ON DELETE CASCADE` (`V1:1074`), so deleting the resource row would remove the media row anyway. |
| S3 | No context authorizes its target at request time | **Confirmed** | Medium | `J:resource/controller/ResourceController.java:68-77` maps the context with no checks. `resource_metadata:create` (`P:resource_metadata.yaml:7-11`) is never called (no `CREATE` in `ResourceServiceImpl`). Combined with the unsigned size (`J:resource/service/S3StorageClient.java:36-49`) and **no rate limit (not in the report)**, any user can mint unlimited 15-minute, 5 GB PUT URLs under `game/<any>/` or `chat/<any>/`. That is a cost and storage abuse vector, bounded only by the 60-minute cleanup. |
| S4 | `confirmAndLinkResource` does not check context; a profile picture sent through `sendChatMessage` becomes the avatar of the user whose id equals the message id | **Confirmed** | Medium | `J:resource/service/impl/ResourceServiceImpl.java:168-195` sets `ownerEntityId = messageId` and never checks `ownerType`, so the row stays `USER`. `User.profilePicture` picks `getFirst()` with `Sort.by("id")` ASC (`ResourceController.java:132-144`, `J:common/domain/Scrollable.java:10-11`). **This is worse than the report says.** The victim cannot remove it, because `deleteResource` is uploader-only, and the victim's later uploads never show, because the lowest id wins. The client's "delete old picture" call then fails with FORBIDDEN. The attacker cannot choose which user gets hit (message ids come from a sequence), so it is untargeted but persistent defacement. The other cross-context paths are **Low**: generic `confirmUpload` on CHAT or GAME rows, and a chat resource requested for room A then sent in room B. In both cases the uploader can only place their own bytes where they can already post. |
| S5 | Presigned PUT can be reused to overwrite an object after confirm | **Confirmed** | Medium (it defeats any confirm-time check) | The URL lives 15 minutes (`application.yaml:65`), there is no `ifNoneMatch`, and S3 PUT replaces objects. Content-Type is signed, so only the bytes can be swapped. Two smaller follow-ons, Low and orphan-only: after `deleteResource` or a SINGLE replace, a still-valid URL can re-create the deleted key. |
| S6 | Attacker-chosen stored and served Content-Type | **Confirmed** | Low–Medium | The type is declared by the client, signed and stored. The presigned GET has no response overrides (`S3StorageClient.java:51-63`). The page runs on the bucket origin, which holds no app cookies. |
| S7 | `NoSuchKeyException` → INTERNAL_ERROR | **Confirmed** | Low | `objectExists` returns `true` or throws (`S3StorageClient.java:65-71`). `J:configuration/api/exception/GraphQLExceptionAdvice.java` has no handler for it. **A related bug the report missed:** `sendChatMessage` catches *any* `ResourceNotFoundException`, including a missing resource row, and returns `ChatRoomNotFoundError(e.getMessage(), (Long) e.getFieldValue())` (`J:notification/controller/ChatMessageController.java:~168-170`). The result is a "chat room not found" error that echoes the resource id as `chatRoomId`. |
| S8 | `User.profilePicture` returns the oldest upload | **Confirmed** | Low on its own; turns S4 into a persistent problem | ASC by id plus `getFirst()`. The client works around it with a fire-and-forget delete (`W:components/profile/profile-avatar.tsx:122-130`). |
| S9 | LOCAL storage is dead code and a path traversal | **Partly confirmed** | Info | Dead code: confirmed. The controller hardcodes `REMOTE` (`ResourceController.java:87`), there is no multipart endpoint, and `ResourceServiceImpl` hard-requires `S3StorageClient`, which makes its `@ConditionalOnProperty` meaningless. The download "URL" is a filesystem path (`:141-143`). Traversal: **overstated.** The key is `<prefix>/<id>/<uuid>_<filename>`, so `..` always follows a `<uuid>_…` component that does not exist. POSIX resolution fails with ENOENT before `..` applies, and `Path.of` does not normalize. It is exploitable only on Windows, which normalizes lexically, and the code is unreachable anyway. S3 treats keys literally, and a browser that normalizes dot-segments only breaks the signature. Deleting LOCAL is still right, but for hygiene, not because it is a live vulnerability. |
| S10 | `logoResourceId` is an unvalidated pointer | **Confirmed, latent** | None today; **High once N7's `logo` ships as written** | No output resolves it today. N7 keeps the `logoResourceId` input (`0104 design.md:1150`) and resolves `logo` through the profile-picture loader. A league admin could then point a PUBLIC league's logo at any sequential resource id, including another user's DM attachment, and the resolver would publish a download URL for it. This is the strongest argument for the owner-resolved model. |
| S11 | Typed errors on `confirmUpload` / `confirmGameMediaUpload` (**new; the report treats the transaction model as fine**) | **New finding, high confidence from Spring semantics; pin with an integration test** | Low for security, **High for the design** | Controller-level `@Transactional` (`ResourceController.java:96`, `GameMediaController.java:291`) wraps calls to `@Transactional` service proxies, which join the transaction (REQUIRED). When `ResourceNotFoundException` (a `RuntimeException`, `J:common/exception/ResourceNotFoundException.java:10`) propagates out of the inner proxy, `globalRollbackOnParticipationFailure` (default `true`) marks the transaction rollback-only. The controller catches the exception and returns the DTO. The commit then throws `UnexpectedRollbackException`, so the client sees INTERNAL_ERROR. There is no `noRollbackFor` anywhere in `src/main`. `ResourceControllerGraphQlTest` passes only because it mocks the service, and **no integration test exercises any upload mutation**. |
| S12 | Concurrent double confirm or double `sendChatMessage` with the same `resourceId` (**new**) | **New finding** | Low | `findByIdAndResourceStatus` takes no lock and `ResourceMetadata` has no `@Version`. Two sends both see REQUESTED. The second one overwrites `ownerEntityId`, so the first media message resolves to `null`. |

Smaller items in the report that I confirmed:
- `@Argument` without `@Valid` (`ResourceController.java:61`).
- Mime fallback to IMAGE (`GameMediaServiceImpl.java:386-394`).
- S3 delete runs before the DB delete (`ResourceServiceImpl.java:163-164`).

**Not security-relevant, but noted:**
- `ResourceService.getGameMedia` (`ResourceServiceImpl.java:250-281`) has no callers.
- A soft-deleted `MediaChatMessage` keeps its PERMANENT resource (`ChatMessageServiceImpl.java:304-325`).

Both are out of scope here; mention them in the U2 PR description, but do not delete them in passing.

---

## 3. GraphQL review (rule by rule)

### 3.1 `UploadContextInput` arms

| Item | Rule | Assessment |
|---|---|---|
| New `leagueLogo` / `groupLogo` / `organizationLogo` arms on the existing `@oneOf` | `GQL:15,80-89`, `SD:130-147` | **Agree.** Use separate arms, not one `ownerLogo: OwnerRefInput`. `Organization` is not an `Owner` (C8: League and Group only), and `Owner` is not on `main` yet (B7). |
| Rename the existing `UserProfilePictureUploadContext` / `GameMediaUploadContext` / `ChatMediaUploadContext` to `…Input` | `GQL:77` | **Agree.** This costs the client nothing: `W:app/[locale]/upload/actions.ts:46-51` inlines `__args`, so the client never names the types. Do it in U2. |
| `UserProfilePictureUploadContextInput { placeholder: Boolean }` | `SD:238` (descriptions) | Keep it. An input object needs at least one field, so this is a placeholder for an empty arm. Its doc comment ("no resize support yet") is misleading; reword it to "Unused; present because input objects need one field." |
| Arm IDs `ID!` | `GQL:30-35`, backend `CLAUDE.md` | OK. |

### 3.2 Errors and unions (C1, C2, C8, C9)

| Item | Rule | Assessment / change |
|---|---|---|
| `InvalidInputError` for mimeType, size and allowlist failures | C1 (server-only argument rules), `G:errors.graphqls:12-13` | **Justified.** The client mirrors only a stale copy of the allowlist (`W:lib/upload-validation.ts`). The policy is owned by the server and varies by purpose, so it is not shape-only. The *shape* bounds stay top-level BAD_REQUEST through `@Argument @Valid` (C1, C2 "shape-only first"). The client's Zod already mirrors `filename ≤ 255`, `mimeType ≤ 127` and `size > 0` (`actions.ts:32-36`), so that part is C1-exact. |
| `InvalidInputError(field "context", code)` for target lifecycle (archived, read-only, not in progress) | C1, C2 step 4 | **Weakly justified.** C1 limits `InvalidInputError` to rules "a form can map to a field", and `context` is not a form field. Either keep it with `field: null` (the field is nullable, per C6) and codes `TARGET_ARCHIVED` / `TARGET_READ_ONLY` / `TARGET_NOT_ACCEPTING_MEDIA`, or add one `UploadTargetUnavailableError { message, code }`. I prefer `field: null`, which adds no new type. This only applies to `requestUpload`. The confirm paths owned by core and notification **must use their existing domain types**: `GameNotInProgressError` (`G:game-media.graphqls:432`) and `ChatRoomReadOnlyError`. |
| `UploadTargetNotFoundError { targetId: ID! }` (generic instead of `<X>NotFoundError`) | C2 step 2 | **Justified deviation.** It echoes only the caller-supplied id, as C2 requires, and the resource module cannot build league DTOs. Passing the owner's DTO through the SPI is not an option either: it violates `RES:171` (services return domain objects). **Missing:** it also belongs in `ConfirmUploadResult`, because the guard's re-check at confirm can find that the target was deleted or became unreadable after the request. |
| `UploadNotPermittedError implements Error & AuthorizationError` | C1, C8 | **Justified deviation, with the reason stated in the SDL description.** C8 wants `Insufficient<Domain>RoleError` for role-based denials. The domain here is the upload target, and the resource module cannot import `InsufficientLeagueRoleError` and similar types. The client treats every `AuthorizationError` the same way (C2 client mapping). Both interfaces are listed explicitly (C8). OK. |
| `UploadRejectedError { reason: UploadRejectionReason! }` | C1, C8 (full-word enums), C9 (record named exactly `UploadRejectedError` for `ClassNameTypeResolver`) | **Agree with the type. Trim the enum.** C6 says "do not declare a value … for a state the service cannot produce". `CONTENT_TYPE_MISMATCH` cannot happen while Content-Type is signed. `FILE_TOO_LARGE` cannot happen at confirm, because the request already rejects an oversize declaration and Content-Length is signed (or the size check falls under `SIZE_MISMATCH`). Ship `NOT_UPLOADED`, `CONTENT_MISMATCH`, and `SIZE_MISMATCH` only if the presign test shows Content-Length is unsigned. If an impossible state ever happens, log it and map it to `CONTENT_MISMATCH`. |
| `WRONG_UPLOAD_CONTEXT` as `InvalidInputError(field "resourceId")` | C2, `SEC:131` | **Simplify.** Return `ResourceNotFoundError` instead. From the point of view of each confirm endpoint there is "no pending upload of this kind with this id". It leaks nothing (the row belongs to the caller), and it keeps `InvalidInputError` out of `ConfirmUploadResult` and `ConfirmGameMediaUploadResult`. |
| `ConfirmGameMediaUploadResult` adds `InsufficientGameRoleError` | C1 ("legacy core keeps top-level FORBIDDEN"), `G:errors.graphqls:7` | **Phase it.** In U1, keep top-level FORBIDDEN, which matches `addGameMediaLink` and `resolveUrl`, so the security fix carries no SDL change. Add `GameNotInProgressError` in U1: once the status check exists, `GameNotInProgressException` has no advice handler and would surface as INTERNAL_ERROR. That union member is additive, and the client's `errorFragment` (`... on Error { message }`, `W:lib/graphql-fragments.ts:555`) already handles it. Move to `InsufficientGameRoleError` only when a screen needs the copy (C1). |
| `SendChatMessageResult` adds `InvalidInputError \| UploadRejectedError` | C1 | Add `UploadRejectedError`. **Also add `ResourceNotFoundError`** and stop mapping a missing resource to `ChatRoomNotFoundError` (S7): split the `catch` on `e.getResourceName()`, the same way `GameMediaController.java:304` already does. Drop `InvalidInputError` once wrong-purpose returns `ResourceNotFoundError`. |
| `DeleteResourceResult` adds `UploadNotPermittedError` | C1, C2 | Agree. **Missing rule:** limit `deleteResource` to purposes that are confirmed generically (profile picture and logos). GAME_MEDIA and CHAT_MEDIA rows return `ResourceNotFoundError`, because their lifecycle belongs to `deleteGameMedia` and `deleteChatMessage`. Otherwise an uploader can delete the file underneath a game-media row (it cascades) or underneath a chat message. |
| `RequestUploadResult` | C1 | Add `RateLimitedError`. The type already exists (`G:errors.graphqls`). See Java §4.9. |
| Remove `InvalidUploadContextError` | `@oneOf` is validated before the resolver runs; `ResourceController.java:77-78` is unreachable | Agree. Also delete `J:resource/controller/dto/error/InvalidUploadContextError.java`. |
| All mutations keep `@PreAuthorize("isAuthenticated()")` | `SEC:129`, C1 reflection test | OK. |

### 3.3 `RequestUploadResponse`

| Item | Rule | Assessment |
|---|---|---|
| `uploadUrl: String!` | `SD:195`, C6 | Agree, because LOCAL is removed. |
| `uploadHeaders: [UploadHeader!]!` | `SD:197`, `SD:239` | Agree. These headers are a transport contract the client must honour, not internal detail. Build them from `PresignedPutObjectRequest.signedHeaders()` minus `host` and `content-length` (browser-forbidden header names). Generic is justified because the list is derived, not hand-maintained. |
| `expiresAt: DateTime!` | C3 ("new fields only when a client control consumes them"); backend `CLAUDE.md` simplicity | **Drop it.** The client PUTs immediately and no control reads it. |

### 3.4 Logos and `Owner.logo`

| Item | Rule | Assessment |
|---|---|---|
| `League/Group/Organization.logo: Resource` (nullable, "Null when no logo is set.") | C5, C6, `SD:232,239` | Agree. |
| `Owner.logo: Resource` | C8 (`logo` joins `Owner` in the PR that adds N7's `logo`), `SD:234` | Agree, but **it collides with B7.** 0104 puts N7 (logo outputs plus "inputs keep `logoResourceId`") in B7. Amend 0104 N7 *before* B7: B7 delivers only `Invitation/InviteLink.owner`, and U4 delivers `logo` and `Owner.logo`. Without that amendment, B7 implements the pointer model and U4 has to undo it. |
| Drop `logoResourceId` from inputs, outputs and columns | Deviation from N7; justified by S10 | **Strongly agree.** Record it as a formal amendment in the 0104 doc (C-series traceability), not just a deviation note in this design. |
| Resolver: league-module `@BatchMapping` + `ResourceService.getCurrentByOwners(purpose, ids)` + `HashMap` | `RES:167`, backend `CLAUDE.md` (`Collectors.toMap` and nulls), C4 | Agree. Do not reuse the unbounded paging loop (`ResourceController.java:156-176`). |
| Removal through a guarded `deleteResource` rather than `removeLeagueLogo` ×3 | `SD:236-237`, C1 | Agree, given the purpose restriction above. |

### 3.5 Skill gap

The report is right that `SD:110-128` and `RES:146-160` predate C1/C2/C9. The 0104 doc lists that skill update (§3a "Recommended skill updates") but never applied it. Following `ERR` + C1 here is correct. Do not fold the skill edit into an upload PR; it is a separate chore.

---

## 4. Java design review

### 4.1 Transactions and S3 consistency (most important)

1. **Delete controller-level `@Transactional`** on `confirmUpload` and `confirmGameMediaUpload`. Move the orchestration into one service method per path:
   - `ResourceService.confirmUpload(resourceId, principal)`
   - `GameMediaService.confirmUploadedMedia(resourceId, principal)`, which calls `resourceService.verifyAndPromote(...)` and creates the `GameMedia` in the same service transaction
   - `ChatMessageService.sendChatMessage`, which already works this way

   The controller then catches exceptions *after* the outer transaction has rolled back, which is how every other mutation in the repo works. A sealed result value (`Promoted | Rejected(reason) | …`) is an alternative, but exceptions plus outer rollback match the codebase and the "keep the row REQUESTED" rule.
2. **Lock the row.** Add `ResourceMetadataRepository.findWithLockByIdAndResourceStatus` (`@Lock(PESSIMISTIC_WRITE)`), following the `findWithLock*` convention from impl-1. Every confirm path uses it, and it fixes S12. The lock is held across HEAD + ranged GET (~100–300 ms). That is acceptable, because only the uploader contends for their own row.
3. **Bind the sniff to the object that was HEADed.** Use `GetObjectRequest.range("bytes=0-8191").ifMatch(headEtag)`. This costs nothing and closes any gap between HEAD and GET, even if write-once is ever relaxed.
4. **Delete-on-mismatch is fine.**
   - The S3 delete is not transactional, but the intended end state is "object gone, row REQUESTED", and the rollback produces exactly that.
   - The row lock serializes confirms, so a concurrent confirm cannot promote an object that is being deleted.
   - Only confirm deletes, and write-once prevents any other replacement.
5. **The SINGLE replace in §3.5 step 6 has two bugs.**
   - (a) Hibernate's ActionQueue flushes UPDATEs **before** DELETEs. `delete(old)` followed by setting the new row to PERMANENT therefore violates the partial unique index on flush. Use a `@Modifying` bulk delete, or `delete` + `flush()`, before promoting.
   - (b) "Retry once on `DataIntegrityViolationException`" cannot happen inside the same transaction, because Postgres has aborted it. Serialize per owner instead with `SELECT pg_advisory_xact_lock(:purposeHash, :ownerId)`, which is module-agnostic and needs no league table access. Or let the loser fail and have the user retry. Do not retry inside the transaction.
6. **After-commit S3 deletes** (replace, `deleteResource`, the internal game-media delete) go through `TransactionSynchronization.afterCommit`. If the delete fails there, log a WARN and leave an orphan object. An orphan is acceptable; a dangling row is not. This also fixes the S3-before-DB ordering bug (`ResourceServiceImpl.java:163-164`).

### 4.2 `UploadPurpose` / `FileFormat`

- Replacing `ResourceOwnerType` with a stored `purpose` is right. Each purpose implies one owner kind, and `ChatMessageController.java:213` and the profile-picture resolver switch over cleanly.
- **Drop `ConfirmPath`.** Each confirm caller passes the purpose it expects:
  - core: `GAME_MEDIA`
  - chat: `CHAT_MEDIA`
  - generic: any purpose with `confirmedGenerically() == true`

  A boolean on the enum is enough.
- **`Cardinality` can be a boolean `single`.** These are small simplicity points (backend `CLAUDE.md` §2).
- The policy table belongs in code, not YAML. Agree.
- `owner_entity_id` currently means "room id" while REQUESTED and "message id" once PERMANENT. The confirm check works, because only REQUESTED rows are confirmed. If U2 touches the chat linkage anyway, the cleaner model is `chat_message.resource_id` as an FK, the same as `game_media.resource_id`. That is optional and not required for correctness.

### 4.3 `UploadTargetGuard` SPI and module boundaries

- **Placement.** Put the interface and its decision type in `J:resource/service/`, which is already a `@NamedInterface`. Core (`J:core/package-info.java`) and notification already allow `"resource :: service"` and `"resource :: domain"`. This is the established convention: `GameFinalizationHook` and `GameGroupAccessLookup` live in upstream `core.service`, implemented downstream and constructor-injected (0104 §3a impl-4/impl-5). A new `spi` named interface and its `allowedDependencies` churn are unnecessary.
- **League** (`J:league/package-info.java`) currently has **no** `resource` dependency. U4 adds `"resource :: domain"`, `"resource :: service"` and the converter/dto interfaces needed for `ResourceGraphQLDto`. Check the exact interface names against `ModularityTests`: the existing entries mix forms (`"resource :: dto.error"` against the `controller/dto/error` package). Resource never depends on league, so there is no cycle. Interface injection is not a type dependency (same as `GameFinalizationHook`).
- **Drop `UploadAction`.** REQUEST, CONFIRM and DELETE run the identical check for every purpose:
  - game: read → `game_media:create` → status
  - chat: `chat_message:send` → not read-only
  - logos: read → `*:update` → not archived

  DELETE only exists for logos, where it is the same `*:update` check. Use one method: `UploadTargetDecision check(UploadPurpose, Long targetId, PlaygroundPrincipal)`.
- **Keep the sealed decision** (`Allowed | NotFound | Denied | Unavailable(code)`). It is idiomatic Java 25 (java-best-practice "Sealed Classes") and keeps GraphQL DTOs out of the SPI (`RES:171`).
- **C2 order inside each guard:** load → read → action → lifecycle. Log the denial at WARN at the point it is decided (C2 "log mutation denials"). The game guard must use `GamePermissionPrincipals.build` for `game:read` (C2 step 2). Note that the existing link path checks status **before** authz (`GameMediaServiceImpl.java:105-106,120-121`), which is a C2 violation. Fix the order in the same U1 change.
- **Startup check** (each non-self purpose has exactly one guard) plus its unit test: agree.
- **Request-time authz is defense in depth.** Integrity comes from the confirm-time re-check. That is why U1 can ship confirm-time checks without the SPI.

### 4.4 Tika vs hand-rolled magic bytes

- **Agree on `tika-core` only**, version pinned (3.x `detect(InputStream, Metadata)` with no resource name), wrapped behind a small `FormatSniffer` so the Tika API never leaks.
- The image signatures are trivial. The hard part is video: ftyp brands (`isom/mp41/mp42/avc1/M4V/qt  `, and `heic/mif1`, which must be **rejected**), old QuickTime files without `ftyp`, and the WebM vs Matroska EBML DocType.
- Tika's output needs an alias table: for example `video/x-m4v` → MP4, and possibly `application/mp4`.
- The decision rests on a fixture corpus test, not on which library is used. The report's sniff matrix is the right test. Add fixtures for HEIC, M4V and an ftyp-less MOV.

### 4.5 Verification policy (simplify)

- **Accept any detected format in the purpose's allowlist, and store and serve the detected type.** Reject only when the detected format is outside the allowlist, or the category is wrong.
- Same-category substitution (a PNG named `.jpg`) is harmless once:
  - the key is server-generated (`{prefix}/{target}/{uuid}.{canonicalExt}`)
  - GET overrides `response-content-type` from the DB
  - the converter classifies by `FileFormat.category`
- **Drop the request-time `FILE_EXTENSION_MISMATCH` rule.** OWASP's extension allowlist protects stored filenames in a webroot. Here the user filename reaches neither storage nor type decisions. It only appears in `Content-Disposition`, where the canonical extension can be substituted. The rule mainly causes false rejects (extension-less names from Android pickers, `image/jpg` aliases).
- `MP4 ↔ QUICKTIME` as one family then follows naturally.

### 4.6 Signed Content-Length / If-None-Match on SDK v2 presigned PUT

**Feasibility.** `PutObjectRequest.contentLength` and `ifNoneMatch` are header-bound members. SDK BOM 2.41.23 is well after conditional-write support shipped in the SDK. The SigV4 presigner signs the headers present on the marshalled request. I expect both to show up in `signedHeaders()`, but treat that as unproven until the test passes. S3 then enforces both through the signature: a mismatched `Content-Length` or a missing `If-None-Match` gives SignatureDoesNotMatch (403), and a second PUT gives 412. So **no bucket policy is needed for presigned flows.** The `s3:if-none-match` bucket policy is only defense in depth for other writers.

**How to prove it, in three layers:**
1. **Unit test (no network, first commit of the PR).**
   - Build a real `S3Presigner` with `StaticCredentialsProvider` and region `us-east-1`.
   - Presign `bucket/k` with `contentType`, `contentLength(123)` and `ifNoneMatch("*")`.
   - Assert that `signedHeaders()` contains `content-type`, `content-length` and `if-none-match`.
   - Assert that the URL's `X-Amz-SignedHeaders` lists the same names.

   This tests `S3StorageClient` directly. `AbstractIntegrationTest` mocks `S3Presigner`, so it cannot catch this.
2. **Optional MinIO Testcontainer test** proving server enforcement: wrong length → 403, second PUT → 412. MinIO and LocalStack support for `If-None-Match` on PUT is unverified; if unsupported, skip this layer rather than fake it.
3. **One manual check against real S3** when anything is deployed (memory: nothing is deployed today).

**Fallback** if `content-length` is not signed: the size is enforced at confirm (HEAD), and the pre-confirm exposure is storage abuse only, now bounded by the rate limit. If `if-none-match` is not signed, fall back to the quarantine prefix.

### 4.7 Quarantine-prefix alternative

- How it works: the client PUTs to `incoming/{uuid}`, then confirm runs `CopyObject` to the final key with `MetadataDirective.REPLACE` and `copySourceIfMatch(etag)`. No URL is ever minted for the served key, so TOCTOU is closed by construction, without depending on SDK or emulator support.
- What it adds:
  - a lifecycle rule on `incoming/` as an orphan backstop
  - it also closes the "re-create a deleted key" orphan case (S5)
- What it costs:
  - a synchronous `CopyObject` inside confirm (seconds for 100 MB video, while holding the row lock)
  - a second key column, or a key rewrite
- **Recommendation:** `If-None-Match` is the primary design, gated by the unit test, and quarantine is the documented fallback. Revisit when scanning or re-encoding arrives, which needs the quarantine prefix anyway.

### 4.8 One-logo-per-owner partial unique index and the V1 convention

- `CREATE UNIQUE INDEX resource_metadata_single_purpose_uidx ON resource_metadata (purpose, owner_entity_id) WHERE resource_status = 'PERMANENT' AND purpose IN ('USER_PROFILE_PICTURE','LEAGUE_LOGO','GROUP_LOGO','ORGANIZATION_LOGO');`
- This has precedent in V1 (`game_media_live_per_game_uniq` at `V1:1081`, `chat_room_league_uidx` at `V1:1740`). Plain `CREATE INDEX`, edited in place, is the convention (0104 impl-2).
- Add a `CHECK (purpose IN (...))`; V1 already uses 25 `CHECK`s.
- Drop `owner_type` and `storage_type`.
- In U4, drop `logo_resource_id` from `league`, `group` and `organization` (`V1:1297,1343,1466`).
- Every PR that edits V1 says in its description that the dev DB must be dropped and recreated (0104 §4 ready gate).
- Consider adding the purpose-specific index in U2, together with the `purpose` column, so V1 is edited in fewer PRs.

### 4.9 Additions the report lacks

- **Rate limit `requestUpload`.** Follow the existing `LinkSubmissionRateLimiter` / `ResolveUrlRateLimiter` pattern in `J:core/service/`. A resource-module limiter keyed by principal returns `RateLimitedError`. Optionally also cap the number of outstanding REQUESTED rows per user.
- **Internal delete for owning modules.** `deleteGameMedia` needs `ResourceService.deleteForOwningModule(resourceId)`, with no Cerbos check and an after-commit S3 delete, called only after the caller's own `game_media:delete` check. Javadoc it as "caller must have authorized". This is the report's `deleteForOwner`; agree.

### 4.10 LOCAL removal

Agree. Remove:
- `ResourceStorageType`, the `storage_type` column, the LOCAL branches and `deleteLocalFile`
- `ResourceStorageProperties.Local` and `application.yaml` `storage.local`
- `S3StorageClient`'s meaningless `@ConditionalOnProperty`
- the client's null-`uploadUrl` branches (`W:components/profile/profile-avatar.tsx:104`, and the same in the game and chat flows)

Use MinIO via `endpointOverride` for offline dev if it is ever needed.

---

## 5. PR breakdown

Backend PRs land on `main` before their client PR, per C10 and the local-only memory. Every backend PR passes the `springboot-verification` loop and `ModularityTests` (C11e).

| PR | Scope | Risk | Tests that pin it (C11 layer) | Client change | Edits V1 |
|---|---|---|---|---|---|
| **U1: upload authz + context integrity** (security) | (1) Move confirm orchestration out of the controllers: drop both controller `@Transactional`s (S11) and add `GameMediaService.confirmUploadedMedia`. (2) In that method, C2 order: `game:read` (`GamePermissionPrincipals`) → `game_media:create` (top-level FORBIDDEN, legacy core) → status `GameNotInProgressError` (additive union member). (3) Owner-type checks on every confirm path: generic = USER only; game = GAME only; chat = CHAT_MESSAGE **and** the same room. A wrong type or room gives `ResourceNotFoundException` → `ResourceNotFoundError`. Split `sendChatMessage`'s catch so it stops answering `ChatRoomNotFoundError` (adds `ResourceNotFoundError` to `SendChatMessageResult`, additive). (4) `findWithLock…` on confirm. (5) `NoSuchKeyException` → `ResourceNotFoundError` (interim; becomes `NOT_UPLOADED` in U3). (6) Internal resource delete for `deleteGameMedia`, with S3 deletes after commit. (7) `@Argument @Valid` plus `@Size(max = 255/127)` and `@Positive`, which the client Zod already mirrors. (8) `User.profilePicture` picks the newest (interim, until U3's SINGLE). (9) Fix the link-path C2 order (read → authz → status). | Low–medium: behavior gets stricter only for invalid callers. Media is now refused for SCHEDULED/FINALIZED/CANCELLED games (see PO-1). | (a) Integration, with `S3Client` stubs for `headObject`: a non-participant gets FORBIDDEN on `confirmGameMediaUpload` and no `game_media` row is created; a SCHEDULED game gives `GameNotInProgressError`; an unreadable private game gives `GameNotFoundError`; sending a USER resource via `sendChatMessage` gives `ResourceNotFoundError` and leaves the victim's `profilePicture` unchanged; a chat resource on `confirmUpload` gives `ResourceNotFoundError`; a room-A resource sent in room B is rejected; the owner deletes a participant's media and the S3 delete is verified after commit; an **unknown `resourceId` on `confirmUpload` returns `ResourceNotFoundError`, not INTERNAL_ERROR** (regression for S11); a missing object gives a typed error; a concurrent double `sendChatMessage` gives exactly one link. (b) `@GraphQlTest`: the new catch split. | None required. Optional: copy for `GameNotInProgressError`. | No |
| **U2: upload policy model + request-time authz** | `UploadPurpose` / `FileFormat`; the `purpose` column with `CHECK`; drop `owner_type` and `storage_type`; partial unique index (or defer it to U3). `UploadTargetGuard` in `resource.service` with self, game and chat guards. Request-time `InvalidInputError` codes, `UploadTargetNotFoundError`, `UploadNotPermittedError`, `RateLimitedError`. Server-generated keys and sanitized display names. Rename the context inputs to `…Input`. Remove `InvalidUploadContextError` and LOCAL; `uploadUrl: String!`. | Medium: V1 schema change and a new SPI. | (c) `UploadPurpose` table, filename sanitizer, guard registry startup check. (b) Each error branch. (a) A non-member requesting `chatMedia` → `UploadTargetNotFoundError`; a participant of a SCHEDULED game → lifecycle `InvalidInputError`; a PDF as a profile picture → `UNSUPPORTED_FILE_TYPE`; an oversize file → `FILE_TOO_LARGE`; the rate limit trips; the key contains no user filename. (e) `ModularityTests`. | **W-U2**: drop the null-URL branches and map the `InvalidInputError` codes and new errors to toasts. Not breaking for the PUT itself. | Yes |
| **U3: write-once + confirm-time verification + serving** (must merge **together with** W-U3) | **First commit:** the presign `signedHeaders()` unit test. Then: presign with `contentLength` + `ifNoneMatch("*")`; `uploadHeaders` (no `expiresAt`); HEAD + ETag-bound ranged GET + Tika sniff; delete-on-mismatch; `UploadRejectedError` (trimmed enum) in all three confirm unions; SINGLE replace (bulk-delete + flush, advisory lock, after-commit S3 delete); `getCurrentByOwners` for `User.profilePicture`; presigned GET `response-content-type` / `response-content-disposition`; converter classifies by `FileFormat.category`. | Medium-high: the PUT contract changes, and between the backend and client merges every client PUT fails with 403. Land them back to back. | (c) Presign signed-headers test; sniff matrix (HTML renamed to `.jpg`, a PNG declared as JPEG accepted and stored as PNG, HEIC rejected, MP4/MOV/M4V brands, WebM vs MKV, MOV without ftyp). (a) `NOT_UPLOADED` keeps the row REQUESTED and a re-PUT then confirm succeeds; a mismatch deletes the object and keeps the row; two concurrent avatar confirms leave exactly one PERMANENT row; a replaced avatar's old object is deleted after commit. (d) Partial unique index. Optional: MinIO 403/412. | **W-U3**: send `uploadHeaders`, treat 412 as "already uploaded, confirm", map `UploadRejectedError.reason`, remove the fire-and-forget delete of the old avatar, and align `upload-validation.ts` limits with PO-2. | Yes (index, if not done in U2) |
| **U4: logos** (after B7; **first amend 0104 N7** and drop logo from B7's scope) | `LEAGUE_LOGO`, `GROUP_LOGO`, `ORGANIZATION_LOGO`; league-module guards (read → `league:update` / `group:update` / `organization:update` → not archived); the purpose-restricted, guard-checked `deleteResource` for SINGLE purposes; `League/Group/Organization.logo` + `Owner.logo` through `@BatchMapping`; drop `logoResourceId` from inputs, outputs, columns, entities, DTOs and converters; league `allowedDependencies` += resource interfaces. | Medium: cross-module and schema-breaking for the unused league surface. | (a) An admin sets, replaces and removes a logo; a second admin replaces the first admin's logo; a non-admin gets `UploadNotPermittedError`; a non-member of a group gets `UploadTargetNotFoundError`; an archived league is refused; a PDF is rejected; an org admin can change a league logo (PO-4). SDL snapshot: no `logoResourceId` anywhere. (e) `ModularityTests`. | **W-U4**: the logo UI, selecting `logo { ... on ImageResource { downloadUrl } }`. | Yes |
| **Later** | EXIF strip on SINGLE-purpose JPEGs (PO-3); bucket CORS (`if-none-match`) and policy when deployed; quarantine + GuardDuty when documents arrive; thumbnails/re-encode; delete the resource on chat-message soft delete; the graphql-best-practice skill update (separate chore). | — | — | — | — |

The ordering rationale:
- **U1 ships alone and first.** It closes S1, S2, S4, S7, S11 and S12 with no SDL break, no V1 edit and no client change.
- **U2 changes the model without touching the PUT.**
- **U3 puts the two TOCTOU halves together** (write-once plus verification) with the client PR they require.
- **U4 waits for B7 and an explicit N7 amendment.**

---

## 6. Product-owner decisions

Each decision has a recommended default.

1. **Which game statuses accept media (uploads and links)?** Today it is IN_PROGRESS/COMPLETE only (`GameMediaServiceImpl.java:350-356`), so U1 will start refusing uploads to FINALIZED (league-confirmed) games. **Default:** IN_PROGRESS, COMPLETE and FINALIZED for both links and uploads, so post-game photos still work.
2. **Size limits.** **Default:** profile picture 5 MB, logos 2 MB, game and chat images 10 MB, video 100 MB (the client's current values). Chat video uses the same limit as game video.
3. **EXIF/GPS stripping on profile pictures and logos.** **Default:** yes, as a follow-up after U3 (cheap and lossless for JPEG). Game and chat photos keep their EXIF for now.
4. **Who may change a league logo.** **Default:** anyone with `league:update`, which includes org admins through the derived role.
5. **Formats.** **Default:**
   - JPEG/PNG/WebP everywhere
   - GIF for game and chat only
   - no SVG logos
   - no HEIC (rely on the browser converting to JPEG)
   - video (MP4/MOV/WebM) for game and chat
