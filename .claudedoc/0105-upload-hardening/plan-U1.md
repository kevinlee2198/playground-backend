# 0105 Backend U1: Upload Authorization and Context Integrity Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Close the upload authorization holes S1, S2, S4, S7, S11 and S12 (see `design-review.md` §2). Every confirm path authorizes its target. Every confirm path accepts only resources of its own kind (and, for chat, its own room). Typed errors must reach the client. U1 ships with no breaking SDL change, no V1 edit and no client change.

**Architecture:**
- Each of the three confirm paths becomes a single service-level `@Transactional` method:
  - generic: `ResourceService.confirmUpload`
  - game: `GameMediaService.confirmUploadedMedia`
  - chat: `ChatMessageService.sendChatMessage`
- No controller has `@Transactional`, so controllers catch domain exceptions only after the service transaction has already rolled back. This removes the `UnexpectedRollbackException` (S11).
- The resource module exposes two `MANDATORY`-propagation primitives:
  - `lockPendingUpload` takes a `PESSIMISTIC_WRITE` lock on the REQUESTED row and checks its owner type, owner entity and uploader.
  - `verifyAndPromote` runs HEAD, then sets the row PERMANENT and optionally links it.
- The owning module runs its own C2 checks between those two calls. Core runs `game:read` → `game_media:create` → status. Chat runs membership → read-only → DM gate.
- `deleteGameMedia` deletes the resource through a no-authz `deleteForOwningModule`. Its S3 object is deleted after commit.

**Tech Stack:** Java 25, Spring Boot 4, Spring GraphQL, Spring Modulith, Spring Data JPA/Hibernate, PostgreSQL 18, Cerbos 0.50 (Testcontainers), AWS SDK v2 S3 (mocked in tests), JUnit 5 + Mockito + AssertJ, Awaitility, Gradle.

**Spec:** `.claudedoc/0105-upload-hardening/design-review.md` is authoritative. It covers §2 S1–S12, §3.2 (union members), §4.1 (transactions) and §5 row **U1** (scope items 1–9 and the listed tests). Background is in `.claudedoc/0105-upload-hardening/research.md`. Conventions are in `.claudedoc/0104-api-client-alignment/design.md` §2 C1–C12. Binding PO decision **PO-1** (below). Line numbers are backend `main` @ `d3507e4d`. Locate code by method name if a range has moved.

**Path prefixes:** `J:` = `src/main/java/com/wilton/playground/`, `T:` = `src/test/java/com/wilton/playground/`, `G:` = `src/main/resources/graphql/`.

## Global Constraints

- **Branch:** `0105-upload-hardening/u1-upload-authz`, based on `main` @ `d3507e4d`. No preconditions.
- **PO-1 (binding):** Game media, both uploads and links, is accepted on **IN_PROGRESS, COMPLETE and FINALIZED** games. It is refused on SCHEDULED, CANCELLED and FORFEITED games with `GameNotInProgressError`. `Game.viewerCan.addMedia` must match exactly: `game_media:create AND gameStatus is IN_PROGRESS, COMPLETE or FINALIZED`. This is C3 parity.
- **No breaking SDL.** The only allowed SDL edits are:
  - two additive union members: `ConfirmGameMediaUploadResult += GameNotInProgressError` and `SendChatMessageResult += ResourceNotFoundError`
  - description text: `GameViewerCan.addMedia`, and the `confirmUpload` / `confirmGameMediaUpload` docs in `G:schema.graphqls`

  Nothing is renamed or removed.
- **No V1 edit** (`src/main/resources/db/**` untouched) and **no Cerbos policy edit** (`cerbos/policies/**` untouched). **No client change required:** the web client gates upload on `viewerCan.addMedia` alone, and its `... on Error { message }` fragment covers the new union members.
- **Transactions (review §4.1.1).** No `@Transactional` on any controller method. A confirm path is exactly one service `@Transactional` method. Resource-module primitives called from another module use `@Transactional(propagation = Propagation.MANDATORY)`, so a caller without a transaction fails fast and never confirms without a held lock.
- **C2 order** on every path this PR touches:
  1. shape-only Bean Validation
  2. load (+ lock)
  3. read check: not-found and unreadable return the same `GameNotFoundError` / `ResourceNotFoundError`, echoing only the caller's id
  4. action check: legacy core keeps **top-level FORBIDDEN** (`AccessDeniedException`), C1
  5. lifecycle/status
  6. target-dependent validation (S3 HEAD)
  7. write
- **Denial logging.** Each authorization denial decided in core media code logs once at WARN: `log.warn("authz_denied principalId={} kind={} id={} action={} outcome={}", principal.id(), "game", gameId, action, outcome)`, where outcome is `NOT_FOUND` or `FORBIDDEN`. Never log keys, URLs or tokens.
- **Wrong context is indistinguishable from an unknown id.** Wrong owner type, wrong room, or a row that is not REQUESTED all throw `new ResourceNotFoundException(ResourceService.RESOURCE_NAME, "id", resourceId)`, which is byte-identical to the unknown-id case. A missing S3 object maps the same way for now (interim; U3 replaces it with `UploadRejectedError.NOT_UPLOADED`).
- **Test conventions.**
  - Unit tests: `MockitoAnnotations.openMocks(this)` + manual constructor injection + `@Nested` + AssertJ. Never `@ExtendWith(MockitoExtension.class)` / `@InjectMocks`.
  - Controller tests: extend `T:common/graphql/AbstractGraphQlTest` with `@MockitoBean`.
  - Integration tests: extend `T:integration/AbstractIntegrationTest` (real Cerbos policies, PostGIS). Its `S3Client` and `S3Presigner` are `@MockitoBean`s. Subclasses `@Autowired` them to stub. They reset after each test, so stub in `@BeforeEach`.
  - Repository tests: extend `T:common/repository/AbstractDataJpaTest`.
- **Tests first.** Write each task's tests, run them, and see them fail for the stated reason before implementing (C11).
- **Backend `CLAUDE.md` rules:**
  - `@Autowired` on every bean constructor; one SLF4J logger per class
  - no `import *`, no inline FQNs
  - no `@Query` where a derived query works
  - `HashMap` loops instead of `Collectors.toMap` with nullable values
  - Edit/Write tools only for file changes (no `sed -i` / heredoc writes)
- **Commits:** one per task. Subject style is `fix(resource): …`, `fix(core): …`, `fix(chat): …`. Every message ends with a blank line and `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`. Use `git commit -m "<subject>" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"`.
- **Out of scope (U2–U4 / Later; do not start):**
  - upload purpose model, request-time target guards, `requestUpload` rate limit, new `InvalidInputError` codes, context-input renames, LOCAL removal, filename sanitizing, purpose-restricted `deleteResource` (U2/U4)
  - write-once presign, content sniffing, `uploadHeaders`, SINGLE replace, size/format allowlists (PO-2, PO-5), `UploadRejectedError` (U3)
  - logos (PO-4) (U4)
  - EXIF stripping (PO-3) (Later)
  - do not delete the dead `ResourceService.getGameMedia`

## Review Focus

These are inputs the spec implies but its listed tests do not exercise. Most likely to bite first:

1. **Retry after a failed confirm.** When a confirm fails (object not uploaded yet, game still SCHEDULED), the whole service transaction must roll back. The row stays REQUESTED, so the same `resourceId` confirms later. Tests:
   - `confirmUpload_objectMissing_thenUploaded_retrySucceeds` (Task 1)
   - `confirmGameMediaUpload_scheduledGame_thenStarted_retrySucceeds` (Task 3)
2. **Game deleted between `requestUpload` and confirm.** `resource_metadata.owner_entity_id` has no FK, so the row survives. Confirm must return `GameNotFoundError`, not INTERNAL_ERROR or a dangling `game_media` row. Test: `confirmGameMediaUpload_gameDeletedAfterRequest_returnsGameNotFoundError` (Task 3).
3. **The client's avatar-replace flow** (request → confirm → fire-and-forget `deleteResource(old)`, `W:components/profile/profile-avatar.tsx:117-130`) must keep working:
   - the new picture shows
   - the old row is gone
   - its object is deleted only after commit

   Test: `avatarReplaceFlow_newestShown_oldDeletedAfterCommit` (Task 7).
4. **Client retry after a timeout whose first call succeeded.** A second `confirmGameMediaUpload` with the same id must return `ResourceNotFoundError` and leave exactly one `game_media` row. Test: `confirmGameMediaUpload_twice_secondReturnsResourceNotFound_oneGameMediaRow` (Task 3). Concurrent duplicate chat sends: Task 4.
5. **S3 delete failure after commit must not fail the mutation.** The row is already deleted, and the leftover object is an acceptable orphan, logged at WARN. Tests:
   - `afterCommitObjectDeleteFailure_isLoggedNotThrown` (Task 5 unit)
   - `deleteGameMedia_s3DeleteFails_stillReturnsResponse` (Task 5 integration)

---

## Open issues (plan defaults; the owning task's reviewer confirms or overrides)

- **O1: Split resource primitives.** Review §4.1.1 names one `resourceService.verifyAndPromote(...)`. C2 needs the game checks *between* loading and locking the row (which yields the `gameId`) and the HEAD (target-dependent validation). The plan therefore uses `lockPendingUpload` + `verifyAndPromote`. The intent is unchanged.
- **O2: A non-uploader confirming someone else's REQUESTED id keeps top-level FORBIDDEN** (`resource_metadata:confirm`, `P:resource_metadata.yaml:31-39`) instead of collapsing to `ResourceNotFoundError`. This reveals only that a sequential id exists. The plan leaves it unchanged; U2 may collapse it. The owner-type and context checks run *before* the uploader check, so a wrong-context id is `ResourceNotFoundError` for everyone.
- **O3: The link path gains `game:read`** (review U1 item 9: read → authz → status). Visible changes:
  - an unreadable PRIVATE game now returns `GameNotFoundError` from `resolveUrl` / `addGameMediaLink` (previously FORBIDDEN or `GameNotInProgressError`)
  - a stranger on a SCHEDULED public game gets FORBIDDEN (previously `GameNotInProgressError`)

  The client gates on `viewerCan.addMedia`, so the UI does not change.
- **O4: After-commit S3 deletes also cover generic `deleteResource`,** not only the new internal delete (review §4.1.6 lists both; the U1 row names only the internal one). It is the same private helper, and it fixes the S3-before-DB ordering (`ResourceServiceImpl.java:163-164`).
- **O5: `MEDIA_ADD_STATUSES` becomes one shared constant on `GameMediaService`.** Today the set is duplicated in `GameCapabilityServiceImpl.java:66-67` and `GameMediaServiceImpl.java:350-356`. Sharing it means PO-1 edits a single place, and the parity tests pin it.
- **O6: `GameNotInProgressError` keeps its name** (renaming it would break the SDL). Its message changes to "Media can only be added to games that are in progress, complete or finalized. Current status: X".
- **O7: The game confirm path does not lock the `game` row,** so a concurrent forfeit can land between the status check and the insert. FINALIZED and COMPLETE both accept media, so only the FORFEITED race remains. Accepted as Low. Flag it in the PR description.
- **O8: `game_media:create` excludes `game_group_admin` / `game_league_admin`** (`P:game_media.yaml:28-34`). U1 keeps this, because the policy is unchanged and parity still holds. Flagged for a later PO call.

---

## File map

- **Create (main):** none.
- **Modify (main):**
  - `J:resource/repository/ResourceMetadataRepository.java`
  - `J:resource/service/ResourceService.java`
  - `J:resource/service/S3StorageClient.java`
  - `J:resource/service/impl/ResourceServiceImpl.java`
  - `J:resource/controller/ResourceController.java`
  - `J:resource/controller/dto/RequestUploadInputGraphQLDto.java`
  - `J:core/service/GameMediaService.java`
  - `J:core/service/impl/GameMediaServiceImpl.java`
  - `J:core/service/impl/GameCapabilityServiceImpl.java`
  - `J:core/controller/GameMediaController.java`
  - `J:notification/service/impl/ChatMessageServiceImpl.java`
  - `J:notification/controller/ChatMessageController.java`
  - `J:notification/package-info.java`
  - `G:game.graphqls`, `G:game-media.graphqls`, `G:chat.graphqls`, `G:schema.graphqls`
- **Create (test):**
  - `T:integration/UploadTestFixtures.java`
  - `T:integration/ResourceConfirmIntegrationTest.java`
  - `T:integration/GameMediaUploadIntegrationTest.java`
  - `T:integration/ChatMediaUploadIntegrationTest.java`
  - `T:resource/service/impl/ResourceServiceImplConfirmTest.java`
  - `T:resource/service/impl/ResourceServiceImplDeleteTest.java`
  - `T:resource/service/S3StorageClientTest.java`
  - `T:resource/repository/ResourceMetadataRepositoryTest.java`
- **Modify (test):**
  - `T:core/service/impl/GameMediaServiceImplTest.java`
  - `T:core/service/impl/GameCapabilityServiceImplTest.java`
  - `T:core/controller/GameMediaControllerGraphQlTest.java`
  - `T:notification/service/impl/ChatMessageServiceImplTest.java`
  - `T:notification/controller/ChatMessageControllerGraphQlTest.java`
  - `T:resource/controller/ResourceControllerGraphQlTest.java`
  - `T:integration/GameMediaIntegrationTest.java`
  - `T:integration/GameViewerCanIntegrationTest.java`
  - `T:integration/GameRowLockGate.java`

---

### Task 1: Locked, context-checked pending uploads; typed errors reach `confirmUpload` (S11, S4-generic, S7, S12-generic)

**Files:**
- Modify: `J:resource/repository/ResourceMetadataRepository.java:34`. Add the locking finder beside `findByIdAndResourceStatus`.
- Modify: `J:resource/service/S3StorageClient.java:65-71`. Change `objectExists`.
- Modify: `J:resource/service/ResourceService.java`. Add the `RESOURCE_NAME` constant and two methods. Fix the `confirmUpload` Javadoc (`:44-58`): "Only `userProfilePicture` uploads; game and chat resources return not-found."
- Modify: `J:resource/service/impl/ResourceServiceImpl.java`:
  - replace the private `RESOURCE_NAME` (`:53`) with the interface constant
  - rewrite `confirmUpload` (`:104-132`)
  - add the two primitives
  - leave `confirmAndLinkResource` (`:168-195`) as it is (Task 4 deletes it)
- Modify: `J:resource/controller/ResourceController.java:96`. Delete `@Transactional` and its import (`:42`).
- Modify: `G:schema.graphqls:695-701`. Append to the `confirmUpload` description: "Only for userProfilePicture uploads. A resourceId requested for game or chat media returns ResourceNotFoundError."
- Create: `T:integration/UploadTestFixtures.java`, `T:integration/ResourceConfirmIntegrationTest.java`, `T:resource/service/impl/ResourceServiceImplConfirmTest.java`, `T:resource/service/S3StorageClientTest.java`, `T:resource/repository/ResourceMetadataRepositoryTest.java`

**Interfaces:**
- Produces, on `ResourceMetadataRepository`: `@Lock(LockModeType.PESSIMISTIC_WRITE) Optional<ResourceMetadata> findWithLockByIdAndResourceStatus(Long id, ResourceStatus resourceStatus);`. This mirrors `GameRepository.findWithLockById`.
- Produces, on `S3StorageClient`: `boolean objectExists(String key)`. It returns `false` when HEAD throws an `S3Exception` with `statusCode() == 404` (this includes `NoSuchKeyException`), and rethrows any other `S3Exception`.
- Produces, on `ResourceService`:
  - `String RESOURCE_NAME = "resource_metadata";`. This is also the Cerbos kind. Task 4 matches on it.
  - `ResourceMetadata lockPendingUpload(Long resourceId, ResourceOwnerType expectedOwnerType, Long expectedOwnerEntityId, PlaygroundPrincipal principal)`. It runs with `@Transactional(propagation = MANDATORY)`, in this order:
    1. `findWithLockByIdAndResourceStatus(id, REQUESTED)`
    2. `ownerType != expectedOwnerType` → not-found
    3. `expectedOwnerEntityId != null && !expectedOwnerEntityId.equals(row.getOwnerEntityId())` → not-found
    4. existing `resource_metadata:confirm` check (`AccessDeniedException` for a non-uploader)

    Not-found is always `new ResourceNotFoundException(RESOURCE_NAME, "id", resourceId)`.
  - `ResourceMetadata verifyAndPromote(ResourceMetadata pending, Long linkOwnerEntityId)`. Runs with `MANDATORY`.
    - For REMOTE: `!objectExists(key)` → `ResourceNotFoundException(RESOURCE_NAME, "id", pending.getId())`. Keep the existing LOCAL branch unchanged.
    - Then set `PERMANENT`. If `linkOwnerEntityId != null`, set `ownerEntityId`. Save and return.
  - `confirmUpload(resourceId, principal)` keeps its signature and `@Transactional`. Its body is `verifyAndPromote(lockPendingUpload(resourceId, USER, principal.id(), principal), null)`.
- Produces (test support): `final class UploadTestFixtures`, built as `new UploadTestFixtures(S3Client, S3Presigner, JdbcTemplate)`:
  - `void stubPresign()`: `presignPutObject(any(PutObjectPresignRequest.class))` returns a Mockito mock of `PresignedPutObjectRequest` whose `url()` is `https://bucket.test/put`.
  - `void stubObjectPresent()`: `headObject(any(HeadObjectRequest.class))` returns `HeadObjectResponse.builder().build()`.
  - `void stubObjectMissing()`: throws `NoSuchKeyException.builder().statusCode(404).message("missing").build()`.
  - `String requestUpload(HttpGraphQlTester t, String contextLiteral, String mimeType)`: filename `"f.bin"`, size `1024`. Returns `resourceId`. `contextLiteral` is e.g. `"gameMedia: { gameId: 5 }"`.
  - `String typename(HttpGraphQlTester t, String field, String inputLiteral)`: executes `mutation { <field>(input: { <inputLiteral> }) { __typename } }`, **asserts there are no top-level errors**, and returns `__typename`.
  - jdbc readers: `String status(String resourceId)`, `String ownerType(String resourceId)`, `Long ownerEntityId(String resourceId)`, `String key(String resourceId)`.

  Tasks 3–7 use these names unchanged.

- [ ] **Step 1: Write the failing tests**

```java
// ResourceServiceImplConfirmTest: mocks ResourceMetadataRepository, S3StorageClient, PermissionService (allow by default), etc.
@Nested class LockPendingUpload {
  @Test void usesLockingFinder()  { /* verify(repo).findWithLockByIdAndResourceStatus(10L, REQUESTED); verify(repo, never()).findByIdAndResourceStatus(any(), any()) */ }
  @Test void noRequestedRow_throwsNotFound() { /* RNFE: getResourceName()=="resource_metadata", getFieldValue()==10L */ }
  @Test void wrongOwnerType_throwsNotFound_beforeUploaderCheck() { /* row GAME, expected USER → RNFE; verifyNoInteractions(permissionService) */ }
  @Test void wrongOwnerEntity_throwsNotFound() { /* row CHAT_MESSAGE ownerEntityId 7, expected 8 → RNFE */ }
  @Test void nullExpectedOwnerEntity_skipsEntityCheck() { /* row GAME 5, expected (GAME, null) → returns row */ }
  @Test void notUploader_throwsAccessDenied() { /* permission denied → AccessDeniedException */ }
}
@Nested class VerifyAndPromote {
  @Test void objectMissing_throwsNotFound_statusUnchanged() { /* objectExists=false → RNFE fieldValue==row id; row.getResourceStatus()==REQUESTED; verify(repo, never()).save(any()) */ }
  @Test void objectPresent_setsPermanent_keepsOwnerWhenLinkNull() { }
  @Test void linkOwnerEntityId_overwritesOwnerEntity() { /* link 99 → ownerEntityId==99 */ }
}
@Nested class ConfirmUpload {
  @Test void gameRow_throwsNotFound() { }
  @Test void ownProfilePicture_promotes() { /* expected (USER, principal.id()) */ }
}

// S3StorageClientTest (S3Client mock; PlaygroundConfigurationProperties with bucket "b")
@Test void objectExists_404_returnsFalse()  { /* NoSuchKeyException statusCode 404 */ }
@Test void objectExists_403_rethrows()       { /* S3Exception statusCode 403 → assertThatThrownBy(...).isInstanceOf(S3Exception.class) */ }
@Test void objectExists_ok_returnsTrue()     { }

// ResourceMetadataRepositoryTest extends AbstractDataJpaTest (mirror GameMediaRepositoryTest's user/resource setup)
@Test void findWithLockByIdAndResourceStatus_returnsOnlyMatchingStatus() { /* REQUESTED row: (id, REQUESTED) present, (id, PERMANENT) empty */ }

// ResourceConfirmIntegrationTest extends AbstractIntegrationTest; @BeforeEach: fixtures.stubPresign(); fixtures.stubObjectPresent()
@Test void unknownResourceId_returnsResourceNotFoundError_notInternalError() {
  // S11 regression. fixtures.typename(user, "confirmUpload", "resourceId: 999999999") == "ResourceNotFoundError" (typename() fails on any top-level error)
}
@Test void ownProfilePicture_confirm_returnsConfirmUploadResponse() { /* status == "PERMANENT" */ }
@Test void gameMediaResource_onConfirmUpload_returnsResourceNotFoundError_rowStaysRequested() {
  // owner creates a game; requestUpload("gameMedia: { gameId: g }") → confirmUpload → "ResourceNotFoundError"; status == "REQUESTED"
}
@Test void chatMediaResource_onConfirmUpload_returnsResourceNotFoundError() { /* group chat room; context chatMedia */ }
@Test void confirmUpload_objectMissing_thenUploaded_retrySucceeds() {
  // stubObjectMissing → "ResourceNotFoundError", status "REQUESTED"; stubObjectPresent → "ConfirmUploadResponse", status "PERMANENT"
}
@Test void confirmUpload_twice_secondReturnsResourceNotFoundError() { }
```

- [ ] **Step 2: Run the tests and verify they fail**

Run: `./gradlew test --tests "com.wilton.playground.resource.service.impl.ResourceServiceImplConfirmTest" --tests "com.wilton.playground.resource.service.S3StorageClientTest" --tests "com.wilton.playground.resource.repository.ResourceMetadataRepositoryTest" --tests "com.wilton.playground.integration.ResourceConfirmIntegrationTest"`

Expected:
- the unit and repository tests fail to compile (`lockPendingUpload`, `findWithLockByIdAndResourceStatus` and `RESOURCE_NAME` are not defined)
- `S3StorageClientTest.objectExists_404_returnsFalse` fails (the exception escapes)
- after the stubs compile, the integration tests fail:
  - `unknownResourceId…` with an INTERNAL_ERROR top-level error (`UnexpectedRollbackException`)
  - `gameMediaResource…` / `chatMediaResource…` with `ConfirmUploadResponse`
  - `objectMissing…` with INTERNAL_ERROR

- [ ] **Step 3: Implement** the Interfaces above. `ResourceServiceImpl.confirmUpload` calls the two primitives directly (self-invocation inside its own transaction). `S3StorageClient.objectExists` keeps returning `true` on success and ignores the response body.

- [ ] **Step 4: Run the tests and verify they pass.** Use the Step 2 command, plus `--tests "com.wilton.playground.resource.controller.ResourceControllerGraphQlTest"`. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/resource src/main/resources/graphql/schema.graphqls src/test/java/com/wilton/playground/resource src/test/java/com/wilton/playground/integration/UploadTestFixtures.java src/test/java/com/wilton/playground/integration/ResourceConfirmIntegrationTest.java
git commit -m "fix(resource): lock and context-check pending uploads so confirmUpload returns typed errors" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 2: Link path C2 order (read → authz → status) and PO-1 statuses with `viewerCan.addMedia` parity

**Files:**
- Modify: `J:core/service/GameMediaService.java`. Add the constant.
- Modify: `J:core/service/impl/GameMediaServiceImpl.java`:
  - constructor `:78-100`: add `GameService gameService` as the last parameter
  - `resolveUrl` `:102-114` and `addGameMediaLink` `:116-146`: replace `findGameOrThrow` + `validateGameStatusForMedia` + `authorizeCreateAction` with read → authz → status
  - `authorizeCreateAction` `:366-378`
  - `validateGameStatusForMedia` `:350-356`
- Modify: `J:core/service/impl/GameCapabilityServiceImpl.java:66-67`. Delete the private `MEDIA_ADD_STATUSES` and use `GameMediaService.MEDIA_ADD_STATUSES` at `:338`.
- Modify: `G:game.graphqls:387`. Set the description to `"""game_media:create AND gameStatus is IN_PROGRESS, COMPLETE or FINALIZED."""`
- Test: `T:core/service/impl/GameMediaServiceImplTest.java`, `T:core/service/impl/GameCapabilityServiceImplTest.java:283`, `T:integration/GameViewerCanIntegrationTest.java:103-120,371-379`, `T:integration/GameMediaIntegrationTest.java` (nested `Authorization` and `GameStatusCheck`)

**Interfaces:**
- Produces: `GameMediaService.MEDIA_ADD_STATUSES`, typed `Set<GameStatus>` and equal to `Collections.unmodifiableSet(EnumSet.of(IN_PROGRESS, COMPLETE, FINALIZED))`. Both `validateGameStatusForMedia` and the capability flag read it.
- Produces (private, used by Task 3): `Game requireReadableGame(Long gameId, PlaygroundPrincipal principal)`. It runs `gameRepository.findById` then `gameService.isReadable(game, principal)`. If the game is absent or unreadable, it throws `new ResourceNotFoundException("game", "id", gameId)`. The unreadable case first logs `authz_denied … action=READ outcome=NOT_FOUND`.
- Changes: `authorizeCreateAction(Game, PlaygroundPrincipal)` uses `SecurityUtil.canUserPerformAction`. On deny it logs `authz_denied … action=CREATE outcome=FORBIDDEN` and throws `AccessDeniedException`. The Cerbos call and enricher are unchanged.
- Changes: `validateGameStatusForMedia` throws `GameNotInProgressException("Media can only be added to games that are in progress, complete or finalized. Current status: " + status)` when the status is not in `MEDIA_ADD_STATUSES`.

- [ ] **Step 1: Write the failing tests**

```java
// GameCapabilityServiceImplTest.stateGuards (:283)
assertThat(caps.addMedia()).isEqualTo(s == GameStatus.IN_PROGRESS || s == GameStatus.COMPLETE || s == GameStatus.FINALIZED);

// GameMediaServiceImplTest (add @Mock GameService gameService; stub isReadable → true by default)
@Nested class ResolveUrl / AddGameMediaLink {
  @Test void unreadableGame_throwsGameNotFound_beforeAuthz() { /* isReadable false → RNFE resourceName "game"; verifyNoInteractions(gameParticipantUserIdResolver) */ }
  @Test void createDenied_onScheduledGame_throwsAccessDenied_notGameNotInProgress() { /* authz runs before status */ }
  @Test void finalizedGame_isAccepted() { }
  @Test void cancelledGame_throwsGameNotInProgress() { }
}
// existing gameNotInProgressOrComplete_* tests: stub CREATE allowed, since status now runs after authz

// GameViewerCanIntegrationTest: rename :103 to addMedia_whileInProgressCompleteOrFinalized_inviteClosesOnceComplete;
//   after finalizeGameResults: addMedia isTrue (was isFalse), invite isFalse
@Test void parity_addMedia_onFinalizedGame() { /* flag true AND addGameMediaLink → "AddGameMediaLinkResponse" */ }
@Test void parity_addMedia_onCancelledGame() { /* cancelGame from SCHEDULED; flag false AND addGameMediaLink → "GameNotInProgressError" */ }

// GameMediaIntegrationTest
@Test void addGameMediaLink_onFinalizedGame_succeeds() { }
@Test void stranger_onScheduledPublicGame_getsForbidden() { /* top-level FORBIDDEN, not GameNotInProgressError (C2 order) */ }
@Test void stranger_onPrivateGame_getsGameNotFoundError() { /* both resolveUrl and addGameMediaLink → __typename "GameNotFoundError" */ }
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.core.service.impl.GameMediaServiceImplTest" --tests "com.wilton.playground.core.service.impl.GameCapabilityServiceImplTest" --tests "com.wilton.playground.integration.GameViewerCanIntegrationTest" --tests "com.wilton.playground.integration.GameMediaIntegrationTest"`. Expected failures:
  - the unit tests fail to compile (no `GameService` constructor parameter)
  - FINALIZED asserts get `false` / `GameNotInProgressError`
  - the scheduled-stranger test gets `GameNotInProgressError`
  - the private-game test gets FORBIDDEN

- [ ] **Step 3: Implement** the Interfaces above. `resolveUrl` and `addGameMediaLink` both run `requireReadableGame` → `authorizeCreateAction` → `validateGameStatusForMedia` → their existing rate-limit, duplicate and write steps. Verify there is no constructor cycle: `GameServiceImpl` does not depend on `GameMediaService`.

- [ ] **Step 4: Run the tests and verify they pass.** Use the Step 2 command, plus `--tests "com.wilton.playground.core.controller.GameMediaControllerGraphQlTest" --tests "com.wilton.playground.integration.GameCapabilityServiceIntegrationTest"`. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/core src/main/resources/graphql/game.graphqls src/test/java/com/wilton/playground/core src/test/java/com/wilton/playground/integration/GameViewerCanIntegrationTest.java src/test/java/com/wilton/playground/integration/GameMediaIntegrationTest.java
git commit -m "fix(core): read-first media link checks; accept media on FINALIZED games with viewerCan.addMedia parity" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 3: `confirmGameMediaUpload` authorizes its game in one service transaction (S1, S4-game, S11-game)

**Files:**
- Modify: `J:core/service/GameMediaService.java:19`. Replace `createGameMediaForUpload(...)` with `confirmUploadedMedia`.
- Modify: `J:core/service/impl/GameMediaServiceImpl.java:148-164`. The body becomes `confirmUploadedMedia`. Keep `determineMediaTypeFromMime` (`:386-394`) unchanged; mime classification is U3.
- Modify: `J:core/controller/GameMediaController.java:291-309`:
  - delete `@Transactional` and its import (`:68`) and the `ResourceMetadata` import (`:42`)
  - call the service
  - add `catch (GameNotInProgressException e) → new GameNotInProgressError(e.getMessage())`
  - keep the existing `"game"` → `GameNotFoundError`, else `ResourceNotFoundError` split
- Modify: `G:game-media.graphqls:382`. `union ConfirmGameMediaUploadResult = ConfirmGameMediaUploadResponse | ResourceNotFoundError | GameNotFoundError | GameNotInProgressError`
- Modify: `G:schema.graphqls:702-705`. Append to the `confirmGameMediaUpload` description: "Requires read access to the game and game_media:create (top-level FORBIDDEN otherwise). The game must be IN_PROGRESS, COMPLETE or FINALIZED (GameNotInProgressError). A resourceId not requested for game media returns ResourceNotFoundError."
- Test: `T:core/service/impl/GameMediaServiceImplTest.java:395-472` (replace nested `CreateGameMediaForUpload` with `ConfirmUploadedMedia`), `T:core/controller/GameMediaControllerGraphQlTest.java` (new nested `ConfirmGameMediaUpload`), `T:integration/GameMediaUploadIntegrationTest.java` (new)

**Interfaces:**
- Consumes: Task 1 `lockPendingUpload`, `verifyAndPromote`, `UploadTestFixtures`; Task 2 `requireReadableGame`, `authorizeCreateAction`, `validateGameStatusForMedia`.
- Produces: `@Transactional GameMedia GameMediaService.confirmUploadedMedia(Long resourceId, PlaygroundPrincipal principal)`. Order:
  1. `pending = resourceService.lockPendingUpload(resourceId, ResourceOwnerType.GAME, null, principal)`
  2. `game = requireReadableGame(pending.getOwnerEntityId(), principal)`
  3. `authorizeCreateAction(game, principal)`
  4. `validateGameStatusForMedia(game)`
  5. `resourceService.verifyAndPromote(pending, null)`
  6. build and save `GameMedia`, the same way as today's `:153-163`

- [ ] **Step 1: Write the failing tests**

```java
// GameMediaServiceImplTest.ConfirmUploadedMedia (lockPendingUpload returns a GAME row with ownerEntityId 1L)
@Test void locksAsGameUpload() { /* verify(resourceService).lockPendingUpload(10L, ResourceOwnerType.GAME, null, principal) */ }
@Test void order_lock_read_authz_status_promote_save() { /* InOrder(resourceService, gameService, permissionService, gameMediaRepository) */ }
@Test void unreadableGame_throwsGameNotFound_neverPromotes() { /* verify(resourceService, never()).verifyAndPromote(any(), any()) */ }
@Test void createDenied_throwsAccessDenied_neverPromotes() { }
@Test void scheduledGame_throwsGameNotInProgress_neverPromotes() { }
@Test void finalizedGame_createsImageMedia() { }
@Test void videoMimeType_createsVideoMedia() { }   // moved from CreateGameMediaForUpload
@Test void resourceFkIsSet() { }                   // moved

// GameMediaControllerGraphQlTest.ConfirmGameMediaUpload (@MockitoBean GameMediaService)
@Test void success_returnsResponse() { }
@Test void resourceMissing_returnsResourceNotFoundError() { /* RNFE("resource_metadata","id",99L) */ }
@Test void gameMissing_returnsGameNotFoundError_withGameId() { /* RNFE("game","id",5L) → gameId "5" */ }
@Test void notInProgress_returnsGameNotInProgressError() { }
@Test void accessDenied_isTopLevelForbidden() { }

// GameMediaUploadIntegrationTest extends AbstractIntegrationTest (fixtures as Task 1; game helpers copied from GameViewerCanIntegrationTest)
@Test void participant_confirmsOnInProgressGame_createsImageMedia() { /* "ConfirmGameMediaUploadResponse"; game.media has 1 ImageMedia */ }
@Test void owner_confirmsOnFinalizedGame_succeeds() { /* PO-1 */ }
@Test void nonParticipant_publicGame_forbidden_noGameMediaRow_resourceStaysRequested() {
  // top-level FORBIDDEN; select count(*) from game_media where game_id = g == 0; fixtures.status(id) == "REQUESTED"
}
@Test void stranger_privateGame_returnsGameNotFoundError() { }
@Test void confirmGameMediaUpload_scheduledGame_thenStarted_retrySucceeds() { /* "GameNotInProgressError" → startGame → "ConfirmGameMediaUploadResponse" */ }
@Test void cancelledGame_returnsGameNotInProgressError() { }
@Test void confirmGameMediaUpload_gameDeletedAfterRequest_returnsGameNotFoundError() { /* deleteGame then confirm */ }
@Test void profilePictureResource_returnsResourceNotFoundError() { /* S4-game: USER row's ownerEntityId is not a gameId */ }
@Test void unknownResourceId_returnsResourceNotFoundError() { /* S11 regression, via fixtures.typename */ }
@Test void objectMissing_returnsResourceNotFoundError_rowStaysRequested() { }
@Test void confirmGameMediaUpload_twice_secondReturnsResourceNotFound_oneGameMediaRow() { }
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.core.service.impl.GameMediaServiceImplTest" --tests "com.wilton.playground.core.controller.GameMediaControllerGraphQlTest" --tests "com.wilton.playground.integration.GameMediaUploadIntegrationTest"`. Expected:
  - compile failure (`confirmUploadedMedia` is not defined)
  - with a temporary stub, the integration tests fail on FORBIDDEN, GameNotFound and status, because today's path performs no checks and creates a row
  - `unknownResourceId` fails with INTERNAL_ERROR

- [ ] **Step 3: Implement** the Interfaces above. `GameMediaController` no longer calls `resourceService.confirmUpload`. It still uses `ResourceService` for the URL resolvers.

- [ ] **Step 4: Run the tests and verify they pass.** Use the Step 2 command, plus `--tests "com.wilton.playground.integration.GameMediaIntegrationTest" --tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest"`. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/core src/main/resources/graphql/game-media.graphqls src/main/resources/graphql/schema.graphqls src/test/java/com/wilton/playground/core src/test/java/com/wilton/playground/integration/GameMediaUploadIntegrationTest.java
git commit -m "fix(core): authorize confirmGameMediaUpload (game:read, game_media:create, status) in one service transaction" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 4: Chat media binds to its own room and type; `ResourceNotFoundError` on `sendChatMessage` (S4, S7, S12)

**Files:**
- Modify: `J:notification/service/impl/ChatMessageServiceImpl.java:202-258`.
  - After the DM gate (`:222-238`) and before `convertSendMessageRequestToChatMessage` (`:240`), for a `SendMediaChatMessageRequest`: `pending = resourceService.lockPendingUpload(resourceId, ResourceOwnerType.CHAT_MESSAGE, chatRoom.getId(), principal)`.
  - Replace `confirmAndLinkResource` (`:243-246`) with `resourceService.verifyAndPromote(pending, savedMessage.getId())`.
- Modify: `J:resource/service/ResourceService.java:105-117` and `J:resource/service/impl/ResourceServiceImpl.java:168-195`. Delete `confirmAndLinkResource`; it now has no callers.
- Modify: `J:notification/controller/ChatMessageController.java:168-169`. Split the catch: `ResourceService.RESOURCE_NAME.equals(e.getResourceName())` → `new ResourceNotFoundError(e.getMessage())`. Otherwise keep the existing `ChatRoomNotFoundError(e.getMessage(), (Long) e.getFieldValue())`.
- Modify: `J:notification/package-info.java:17-19`. Add `"resource :: dto.error"` to `allowedDependencies`.
- Modify: `G:chat.graphqls:425`. `union SendChatMessageResult = SendChatMessageResponse | ChatRoomNotFoundError | MutualFollowRequiredError | ChatRoomReadOnlyError | ResourceNotFoundError`
- Modify: `T:integration/GameRowLockGate.java`. Make the lock step pluggable (see Interfaces); existing callers are unchanged.
- Test: `T:notification/service/impl/ChatMessageServiceImplTest.java`, `T:notification/controller/ChatMessageControllerGraphQlTest.java`, `T:integration/ChatMediaUploadIntegrationTest.java` (new)

**Interfaces:**
- Consumes: Task 1 primitives and fixtures.
- Removes: `ResourceService.confirmAndLinkResource`.
- Produces (test support), in `GameRowLockGate`:
  - The fields `gameRepository`/`gameId` become `Runnable lockStep` + `String label`.
  - The existing public 4-arg constructor keeps its signature, with `lockStep = () -> gameRepository.findWithLockById(gameId).orElseThrow()`.
  - Add `static GameRowLockGate forResourceMetadata(PlatformTransactionManager tm, JdbcTemplate jdbc, Long resourceId)` with `lockStep = () -> jdbc.queryForObject("select id from resource_metadata where id = ? for update", Long.class, resourceId)`.
  - `hold` / `awaitWaiters` / `release` / `close` are unchanged.

- [ ] **Step 1: Write the failing tests**

```java
// ChatMessageServiceImplTest.SendMediaMessage
@Test void locksResourceForThisRoom_beforeSavingMessage_thenLinksToMessage() {
  // InOrder(resourceService, chatMessageRepository):
  // lockPendingUpload(99L, ResourceOwnerType.CHAT_MESSAGE, ROOM_ID, principal) → save(any()) → verifyAndPromote(pending, MESSAGE_ID)
}
@Test void resourceNotFound_neverSavesMessage() { /* verify(chatMessageRepository, never()).save(any()) */ }

// ChatMessageControllerGraphQlTest
@Test void sendChatMessage_resourceMissing_returnsResourceNotFoundError() { /* RNFE("resource_metadata","id",99L) → __typename "ResourceNotFoundError" */ }
// existing sendChatMessage_returnsError_chatRoomNotFoundError stays green

// ChatMediaUploadIntegrationTest (two users; group chat rooms A and B via createGroupChat, as in ChatRoomIntegrationTest)
@Test void memberSendsChatMedia_inRequestedRoom_linksResource() { /* MediaChatMessage.resource.id == resourceId; status PERMANENT */ }
@Test void profilePictureResource_viaSendChatMessage_returnsResourceNotFoundError_rowUntouched() {
  // S4: "ResourceNotFoundError"; status "REQUESTED"; ownerType "USER"; ownerEntityId == sender id; select count(*) from chat_message where chat_room_id = A == 0
}
@Test void resourceRequestedForRoomA_sentInRoomB_returnsResourceNotFoundError() { }
@Test void gameMediaResource_viaSendChatMessage_returnsResourceNotFoundError() { }
@Test void objectMissing_returnsResourceNotFoundError_noMessage() { }
@Test void concurrentDoubleSend_exactlyOneMessageLinked() throws Exception {
  // try (pool; gate = GameRowLockGate.forResourceMetadata(tm, jdbc, rid)) { gate.hold(); submit send ×2; gate.awaitWaiters(2); gate.release(); }
  // typenames == {"SendChatMessageResponse", "ResourceNotFoundError"}; one chat_message row in A; ownerEntityId == that message id
}
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.notification.service.impl.ChatMessageServiceImplTest" --tests "com.wilton.playground.notification.controller.ChatMessageControllerGraphQlTest" --tests "com.wilton.playground.integration.ChatMediaUploadIntegrationTest"`. Expected failures:
  - the S4, cross-room and game-resource tests get `SendChatMessageResponse`
  - the controller test gets `ChatRoomNotFoundError`
  - the concurrency test gets two `SendChatMessageResponse` (both UPDATEs queue behind the gate and then both succeed)
  - `objectMissing` gets INTERNAL_ERROR

- [ ] **Step 3: Implement** the Files list above.

- [ ] **Step 4: Run the tests and verify they pass.** Use the Step 2 command, plus `--tests "com.wilton.playground.ModularityTests" --tests "com.wilton.playground.integration.ChatMessageIntegrationTest" --tests "com.wilton.playground.integration.CoreCancelGameIntegrationTest" --tests "com.wilton.playground.integration.GameLockConcurrencyIntegrationTest"` (the gate refactor touches those). Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/notification src/main/java/com/wilton/playground/resource src/main/resources/graphql/chat.graphqls src/test/java/com/wilton/playground/notification src/test/java/com/wilton/playground/integration/ChatMediaUploadIntegrationTest.java src/test/java/com/wilton/playground/integration/GameRowLockGate.java
git commit -m "fix(chat): bind chat media to its room and type; return ResourceNotFoundError for missing resources" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 5: Game owners and editors can delete uploaded media; S3 deletes run after commit (S2)

**Files:**
- Modify: `J:resource/service/ResourceService.java`. Add `deleteForOwningModule`.
- Modify: `J:resource/service/impl/ResourceServiceImpl.java`:
  - `deleteResource` `:148-166`: replace `deleteBackingFile(resourceMetadata)` (`:163`) with the after-commit helper, called after `delete`
  - add `deleteForOwningModule`
  - add a private `deleteBackingFileAfterCommit(ResourceMetadata)`
- Modify: `J:core/service/impl/GameMediaServiceImpl.java:166-180`. Replace `resourceService.deleteResource(resource.getId(), principal)` with `resourceService.deleteForOwningModule(resource.getId())`. Keep the order: `game_media` is deleted first (`resource_id` is `ON DELETE CASCADE`, `V1:1074`).
- Test: `T:resource/service/impl/ResourceServiceImplDeleteTest.java` (new), `T:core/service/impl/GameMediaServiceImplTest.java:474-527`, `T:integration/GameMediaUploadIntegrationTest.java`

**Interfaces:**
- Produces: `void ResourceService.deleteForOwningModule(Long resourceId)`, with `@Transactional(propagation = MANDATORY)`.
  - Javadoc: "Caller must already have authorized the delete through its own resource (e.g. `game_media:delete`); no Cerbos check here."
  - A missing row throws `ResourceNotFoundException(RESOURCE_NAME, "id", resourceId)`.
  - It deletes the row now and the object after commit.
- Private helper `deleteBackingFileAfterCommit(ResourceMetadata r)`:
  - Capture `storageType` and `key` first.
  - `TransactionSynchronizationManager.registerSynchronization(...)` with `afterCommit()` running the existing per-type delete (`:304-309`).
  - Any `RuntimeException` there is caught and logged as `log.warn("orphaned_object resourceId={} reason={}", id, e.getClass().getSimpleName())`. Do not log the key.
  - Pattern: `GameEventPublisherImpl.java:40-49`.

- [ ] **Step 1: Write the failing tests**

```java
// ResourceServiceImplDeleteTest: @BeforeEach TransactionSynchronizationManager.initSynchronization(); @AfterEach clearSynchronization()
@Test void deleteResource_deletesRowNow_objectOnlyAfterCommit() {
  // verify(repo).delete(row); verify(s3, never()).deleteObject(any());
  // TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit); verify(s3).deleteObject("k")
}
@Test void rollback_neverDeletesObject() { /* forEach(s -> s.afterCompletion(STATUS_ROLLED_BACK)); verify(s3, never()).deleteObject(any()) */ }
@Test void afterCommitObjectDeleteFailure_isLoggedNotThrown() { /* s3.deleteObject throws SdkClientException → afterCommit does not throw */ }
@Test void deleteForOwningModule_skipsCerbos_deletesAfterCommit() { /* verifyNoInteractions(permissionService) */ }

// GameMediaServiceImplTest.DeleteGameMedia
@Test void uploadSource_deletesGameMediaThenResourceViaOwningModule() {
  // InOrder: gameMediaRepository.delete(gm) → resourceService.deleteForOwningModule(20L); verify(resourceService, never()).deleteResource(any(), any())
}

// GameMediaUploadIntegrationTest
@Test void ownerDeletesParticipantsUploadedMedia_rowAndObjectRemoved() {
  // participant uploads + confirms; owner deleteGameMedia → "DeleteGameMediaResponse";
  // select count(*) from resource_metadata where id = rid == 0; verify(s3Client).deleteObject(argThat((DeleteObjectRequest r) -> key.equals(r.key())))
}
@Test void deleteGameMedia_s3DeleteFails_stillReturnsResponse() { /* when(s3Client.deleteObject(any(DeleteObjectRequest.class))).thenThrow(SdkClientException.create("down")) */ }
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.resource.service.impl.ResourceServiceImplDeleteTest" --tests "com.wilton.playground.core.service.impl.GameMediaServiceImplTest" --tests "com.wilton.playground.integration.GameMediaUploadIntegrationTest"`. Expected failures:
  - compile failure (`deleteForOwningModule` is not defined)
  - after a stub: the object is deleted before commit
  - the owner-deletes test gets top-level FORBIDDEN (S2)

- [ ] **Step 3: Implement** the Interfaces above.

- [ ] **Step 4: Run the tests and verify they pass.** Use the Step 2 command, plus `--tests "com.wilton.playground.integration.GameMediaIntegrationTest" --tests "com.wilton.playground.resource.controller.ResourceControllerGraphQlTest"`. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/resource src/main/java/com/wilton/playground/core/service/impl/GameMediaServiceImpl.java src/test/java/com/wilton/playground/resource src/test/java/com/wilton/playground/core/service/impl/GameMediaServiceImplTest.java src/test/java/com/wilton/playground/integration/GameMediaUploadIntegrationTest.java
git commit -m "fix(core): let game owners and editors delete uploaded media; delete S3 objects after commit" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 6: `requestUpload` shape validation (C1 top-level BAD_REQUEST)

**Files:**
- Modify: `J:resource/controller/ResourceController.java:61`. Use `@Argument @Valid RequestUploadInputGraphQLDto input` (import `jakarta.validation.Valid`).
- Modify: `J:resource/controller/dto/RequestUploadInputGraphQLDto.java:6-10`. Set the constraints to `@NotBlank @Size(max = 255) String filename`, `@NotBlank @Size(max = 127) String mimeType`, `@Positive long size` and `@NotNull UploadContextInputGraphQLDto context`. The values mirror the client Zod schema (`W:app/[locale]/upload/actions.ts:32-36`).
- Test: `T:resource/controller/ResourceControllerGraphQlTest.java`

- [ ] **Step 1: Write the failing tests.** Assert BAD_REQUEST the same way as `GameControllerGraphQlTest.java:944-947`, and `verify(resourceService, never()).requestUpload(any(), any())`:
  - `requestUpload_filename256_badRequest`
  - `requestUpload_mimeType128_badRequest`
  - `requestUpload_sizeZero_badRequest`
  - `requestUpload_sizeNegative_badRequest`
  - `requestUpload_blankFilename_badRequest` (today `@NotBlank` is not cascaded)
  - `requestUpload_boundaryValues_ok`: 255 / 127 / size 1 → `RequestUploadResponse`
- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.resource.controller.ResourceControllerGraphQlTest"`. Expected: the five bad-request tests FAIL (the service is called and the response succeeds).
- [ ] **Step 3: Implement** the Files list above.
- [ ] **Step 4: Run the tests and verify they pass** (same command). Expected: PASS.
- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/resource/controller src/test/java/com/wilton/playground/resource/controller/ResourceControllerGraphQlTest.java
git commit -m "fix(resource): validate requestUpload filename and mimeType length and positive size" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 7: `User.profilePicture` resolves the newest confirmed upload (S8, interim until U3 SINGLE)

**Files:**
- Modify: `J:resource/controller/ResourceController.java:132-144`. In `resolveProfilePictures`, pick the highest-id resource per owner instead of `resources.getFirst()` (`:141`). `fetchResourcesByOwners` scrolls ascending by id across windows, so `getLast()` is correct. Add a one-line comment saying this is interim until U3's single-cardinality replace.
- Test: `T:integration/ResourceConfirmIntegrationTest.java`

- [ ] **Step 1: Write the failing tests**

```java
@Test void profilePicture_returnsNewestConfirmed() {
  // request+confirm A, then B (userProfilePicture) → me { profilePicture { id } } == B
}
@Test void avatarReplaceFlow_newestShown_oldDeletedAfterCommit() {
  // A confirmed; B confirmed; deleteResource(A) → "DeleteResourceResponse"; me.profilePicture.id == B;
  // fixtures row for A gone; verify(s3Client).deleteObject(argThat(r -> keyA.equals(r.key())))
}
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.integration.ResourceConfirmIntegrationTest"`. Expected: `profilePicture_returnsNewestConfirmed` FAILS (it returns A).
- [ ] **Step 3: Implement** the Files list above.
- [ ] **Step 4: Run the tests and verify they pass** (same command, plus `--tests "com.wilton.playground.integration.UserIntegrationTest"`). Expected: PASS.
- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/resource/controller/ResourceController.java src/test/java/com/wilton/playground/integration/ResourceConfirmIntegrationTest.java
git commit -m "fix(resource): resolve User.profilePicture to the newest confirmed upload" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 8: U1 ready gate

- [ ] **Step 1:** `./gradlew clean assemble -x test`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 2:** `./gradlew spotlessApply && git diff --exit-code`. Expected: exit 0.
- [ ] **Step 3:** `./gradlew test`. Expected: all tests pass, including `ModularityTests`, `SchemaConventionsTest` and every Cerbos-backed integration suite. Record total and passed.
- [ ] **Step 4: Scope checks.**
  - `git diff main --stat -- src/main/resources/db cerbos/policies` must be empty (no V1 edit, no policy edit).
  - `git diff main -- src/main/resources/graphql` may show only these changes:
    - the two added union members
    - the `addMedia` description
    - the two `schema.graphqls` description additions
  - `grep -rn "@Transactional" src/main/java --include=*Controller.java` must have no annotation hits.
  - `grep -rn "confirmAndLinkResource\|createGameMediaForUpload" src/` must have no hits.
- [ ] **Step 5: Phase 4 greps** (`springboot-verification`). None of these may show new hits:
  - `grep -rn "System\.out\.print" src/main/ --include="*.java"`
  - `grep -rn "password\s*=\s*\"\|sk-\|api_key" src/main/`
  - `grep -rn "e\.getMessage()" src/main/ --include="*.java"`. New hits are allowed only on domain exceptions (`ResourceNotFoundException`, `GameNotInProgressException`).
- [ ] **Step 6: Phase 5 diff review** (`git diff --stat main...`). Checklist:
  - no debug logs
  - typed errors mapped on all three confirm paths
  - `@Transactional` / `MANDATORY` on the new service methods
  - no wildcard imports
  - no key, URL or token in any log line

  The PR description contains:
  - the VERIFICATION REPORT
  - the S-findings closed: S1, S2, S4, S7 (incl. the chat mis-mapping), S11, S12
  - PO-1
  - the behaviour changes in O3
  - O2, O7 and O8 as known follow-ups
  - "No V1 change; no client change required"

  Per team rule it must **not** link `.claudedoc` files. Mark ready only when the report says READY.

---

## Later PRs (not U1)

- **U2:**
  - `UploadPurpose`/`FileFormat` model
  - request-time `UploadTargetGuard`s with `UploadTargetNotFoundError` / `UploadNotPermittedError`
  - `requestUpload` rate limit (`RateLimitedError`)
  - purpose-restricted `deleteResource`
  - server-generated keys and sanitized names
  - context-input `…Input` renames
  - LOCAL removal
  - mention the dead `getGameMedia` and the soft-deleted chat-media resource in the PR description
- **U3:**
  - write-once presign (`contentLength` + `ifNoneMatch`) with the signed-headers unit test first
  - `uploadHeaders`
  - Tika sniffing
  - `UploadRejectedError` (`NOT_UPLOADED` replaces U1's interim `ResourceNotFoundError` for a missing object)
  - SINGLE replace (replaces Task 7's interim)
  - response content-type/disposition
  - **PO-2** size limits (profile 5 MB, logos 2 MB, game/chat images 10 MB, video 100 MB)
  - **PO-5** formats (JPEG/PNG/WebP everywhere; GIF game/chat only; no SVG logos; no HEIC; MP4/MOV/WebM video for game/chat)
- **U4:**
  - logos, owner-resolved
  - **PO-4** (`league:update` incl. org admins)
  - drop `logoResourceId`
  - first amend 0104 N7
- **Later:** **PO-3** EXIF/GPS strip on profile pictures and logos; bucket CORS/policy once deployed; the graphql-best-practice skill update.

## Self-review notes

- **Spec coverage** (review §5 U1 items):
  - (1) controller `@Transactional` removed, confirm moved into services → Tasks 1, 3
  - (2) game C2 order + `GameNotInProgressError` → Task 3
  - (3) owner-type checks (generic USER, game GAME, chat CHAT_MESSAGE + same room) and the catch split → Tasks 1, 3, 4
  - (4) `findWithLock…` → Task 1, used by Tasks 1, 3 and 4
  - (5) `NoSuchKeyException` → `ResourceNotFoundError` → Task 1
  - (6) internal delete + after-commit → Task 5
  - (7) `@Valid` bounds → Task 6
  - (8) newest profile picture → Task 7
  - (9) link-path C2 order → Task 2
  - PO-1 + `addMedia` parity → Task 2
- **Listed tests**, all present:
  - non-participant FORBIDDEN with no row → T3
  - SCHEDULED → T3
  - private game → T3
  - USER resource via chat → T4
  - chat resource on `confirmUpload` → T1
  - room A→B → T4
  - owner deletes participant media → T5
  - S11 regression → T1 and T3
  - missing object → T1, T3, T4
  - concurrent double send → T4
  - `@GraphQlTest` catch splits → T3, T4
- **Type consistency:** these names are defined once and reused by name in later tasks:
  - `lockPendingUpload(Long, ResourceOwnerType, Long, PlaygroundPrincipal)`
  - `verifyAndPromote(ResourceMetadata, Long)`
  - `deleteForOwningModule(Long)`
  - `ResourceService.RESOURCE_NAME`
  - `GameMediaService.MEDIA_ADD_STATUSES`
  - `confirmUploadedMedia(Long, PlaygroundPrincipal)`
  - `requireReadableGame(Long, PlaygroundPrincipal)`
  - `UploadTestFixtures.{stubPresign, stubObjectPresent, stubObjectMissing, requestUpload, typename, status, ownerType, ownerEntityId, key}`
  - `GameRowLockGate.forResourceMetadata`
- **Proportion:** the plan gives signatures, check order, test names and assertions. Bodies appear only where the order or the lock semantics decide them.
