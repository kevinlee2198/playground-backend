# 0105 Backend U2 + Client W-U2: Upload Policy Model and Request-Time Authorization Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give every upload a declared purpose with a server-owned policy. `requestUpload` authorizes its target and rejects disallowed declared files before it mints a URL, with typed errors. W-U2 then aligns the client with those rules.

**Architecture:**
- `UploadPurpose` (resource module) is the policy table: key prefix, allowed `FileFormat`s, byte limits. It replaces `ResourceOwnerType` and is stored in a `purpose` column.
- The owning module authorizes the target. `UploadTargetGuard` lives in `resource.service`, is implemented by core, notification and resource, and returns a sealed `UploadTargetDecision`. `UploadTargetGuards` indexes the implementations and fails startup if a non-logo purpose lacks exactly one.
- `requestUpload` remains one service transaction: guard → declared-file policy → rate limit → write. Failures are typed exceptions, mapped by the controller after rollback.
- LOCAL storage goes away. The PUT contract does not change; that is U3.

**Tech Stack:** Java 25, Spring Boot 4, Spring GraphQL, Spring Modulith, Spring Data JPA/Hibernate, PostgreSQL 18, Cerbos 0.50, Bucket4j 8.21, AWS SDK v2 S3 (mocked in tests), JUnit 5 + Mockito + AssertJ. Client: Next.js 16, Vitest, Playwright.

**Spec:** `.claudedoc/0105-upload-hardening/design-review.md` is authoritative (§3.2, §4, §5 row U2, §6). `research.md` §3 and §3.9 are background; the review supersedes them where they differ. `plan-U1.md` "Later PRs" and O2. `.claudedoc/0104-api-client-alignment/design.md` §2 C1–C12. Decisions below marked D1–D12 settle what those documents leave open. Line numbers are backend `main` @ `2846fb2f` and client `main` @ `21c2659`. Locate code by name if a range has moved.

**Path prefixes:** `J:` = `src/main/java/com/wilton/playground/`, `T:` = `src/test/java/com/wilton/playground/`, `G:` = `src/main/resources/graphql/`, `V1:` = `src/main/resources/db/migration/V1__initial_schema.sql`, `W:` = client repo root `/home/kevinlee/workspace/playground/playground-web-client/`.

**Skill citations:** `GQL` = `.claude/skills/graphql-best-practice/SKILL.md`; `SD`/`RES`/`SEC` = its `references/schema-design.md`/`resolvers.md`/`security.md`; `PG` = `postgres-patterns`; `JPA` = `jpa-patterns`; `CB` = `cerbos-patterns`; `SEC-B` = `springboot-security`; `SP` = `springboot-patterns`. `DB-R` = `.claude/agents/database-reviewer.md`.

## Global Constraints

- **Branch:** `0105-upload-hardening/u2-upload-policy`, based on `main` @ `2846fb2f`. Client branch `0105-upload-hardening/w-u2-upload-policy`, based on client `main` once the B8 sync PR has merged.
- **Binding product decisions (do not reopen):**
  - Media is accepted on IN_PROGRESS, COMPLETE and FINALIZED games.
  - Limits: profile picture 5 MB, logo 2 MB, image 10 MB, video 100 MB.
  - Formats: JPEG/PNG/WebP everywhere; GIF for game and chat only; no SVG; no HEIC; video MP4/MOV/WebM for game and chat.
  - EXIF stripping is a later follow-up.
  - `league:update` may change logos (U4).
- **C2 order on `requestUpload`:** shape (`@Argument @Valid`, already shipped) → load → read → action → lifecycle → declared-file policy → rate limit → write. Nothing about the target leaks before the read check.
- **Transactions.** No `@Transactional` on a controller. `requestUpload` is one service `@Transactional`; typed exceptions leave it, roll it back, and are caught in `ResourceController`.
- **Guards never throw for a denial and never catch an exception from a `@Transactional` proxy.** Catching one inside `requestUpload`'s transaction marks it rollback-only and turns a typed error into `UnexpectedRollbackException` (S11). Guards load with repository `Optional` finders.
- **Guards must not inject `GameMediaService` or `ChatMessageService`.** Both depend on `ResourceService`, and Spring Boot refuses circular references by default. A static walk of the constructors shows `GameServiceImpl`, `GameOwnershipResolver`, `GameParticipantUserIdResolver`, `GamePermissionPrincipals` and `PermissionService` do not reach `ResourceServiceImpl`. `@GraphQlTest` cannot catch a cycle; only a full-context test can (Task 4, the first commit where `ResourceServiceImpl` depends on `UploadTargetGuards`).
- **No `allowedDependencies` edit.** Core and notification already allow `resource :: domain` and `resource :: service`. `ModularityTests` stays green.
- **No Cerbos policy edit.** `git diff main -- cerbos/policies` stays empty.
- **Scope fence (U3/U4, do not start):** write-once presign, `contentLength`, `ifNoneMatch`, `uploadHeaders`, Tika sniffing, `UploadRejectedError`, SINGLE replace, the partial unique index, response content-type/disposition, converter classification by category, logo context arms and guards, `logoResourceId`. Do not delete `getGameMedia`, `getResourcesByOwner` or the chat-media resource on soft delete.
- **Denial logging (C2).** Each guard denial logs once at WARN: `log.warn("authz_denied principalId={} kind={} id={} action={} outcome={}", principal.id(), kind, targetId, action, outcome)`, where outcome is `NOT_FOUND` or `DENIED`. Lifecycle refusals are not denials and are not logged. Never log keys, URLs or filenames.
- **Test conventions:** as `plan-U1.md`. Unit tests use `MockitoAnnotations.openMocks(this)` + manual constructor injection + `@Nested` + AssertJ. Controller tests extend `T:common/graphql/AbstractGraphQlTest`. Integration tests extend `T:integration/AbstractIntegrationTest` (real Cerbos, PostGIS; S3 mocked, reset per test). Repository tests extend `T:common/repository/AbstractDataJpaTest`.
- **Every test ends in an assertion.** "Does not throw" cases use `assertThatCode(...).doesNotThrowAnyException()`. "Accepted" cases assert the returned `PresignedUrlResponse.url()` and `verify(repo).save(any())`. `secondPermanentProfilePicture…` flushes and asserts two rows through `findByPurposeAndOwnerEntityIdInAndResourceStatus`.
- **Tests first.** Write each task's tests, run them, and see them fail for the stated reason (C11).
- **Backend `CLAUDE.md` rules:** `@Autowired` on bean constructors; one SLF4J logger per class; no `import *`, no inline FQNs; no `@Query` where a derived query works; schema changes go in V1; Edit/Write tools only for file changes.
- **Client `CLAUDE.md` rules:** W-U2 implementers load `vercel-react-best-practices`, `web-design-guidelines` and `json-to-graphql-query-guidelines` first. All text stays in `messages/en.json`. Capture test output to a file.
- **Commits:** one per task. Subject style `feat(resource): …`, `refactor(resource): …`. Use `git commit -m "<subject>" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"`. PR bodies end with the `🤖 Generated with [Claude Code](https://claude.com/claude-code)` line and never link `.claudedoc` files.

## Decisions

**D1: The known conflict is resolved in favour of U2. Request-time allowlist and declared-size checks belong in U2; U3 verifies the bytes.** Confirmed against the code:
- `plan-U1.md` lists PO-2/PO-5 under U3, but that list is a grouping, not an analysis. The check needs only `UploadPurpose`, `input.mimeType()` and `input.size()`, all available in `requestUpload` once Task 1 lands. Nothing in U3 is a prerequisite: `S3StorageClient.generatePresignedUploadUrl` is untouched.
- Review §5's U2 tests (`UNSUPPORTED_FILE_TYPE`, `FILE_TOO_LARGE`) require it, and U3 consumes the same table for its confirm-time checks.
- **The split:** U2 enforces what the client *declares*. U3 enforces what was *stored*. Until U3 signs `Content-Length`, a client that lies at request time can still PUT other bytes, so the U2 PR must say PO-2/PO-5 are enforced on declared values only.
- **Consequence:** the client alignment review §5 places in W-U3 moves to W-U2, because the server starts rejecting those files in U2.

**D2: Drop `owner_type` and `storage_type` now.** Each purpose implies one owner kind, except that `CHAT_MEDIA` holds the room id while REQUESTED and the message id once PERMANENT, so `owner_type` would be a redundant column that can disagree with `purpose`. All three readers switch cleanly (`ResourceController:136`, `ChatMessageController:217`, `getGameMedia`). `storage_type` has one reachable value once LOCAL is gone, and the entity field cannot survive LOCAL removal anyway. Doing both with the `purpose` column means one V1 edit and one dev-DB reset.

**D3: The partial unique index waits for U3. It cannot ship in U2.** Review §4.8 suggests considering it here. Refuted: replace-on-confirm is U3, and the client confirms the new avatar *before* deleting the old one (`W:src/components/profile/profile-avatar.tsx:116-130`), as does `ResourceConfirmIntegrationTest.avatarReplaceFlow_newestShown_oldDeletedAfterCommit`. With the index, the second `confirmUpload` hits a unique violation and every avatar change becomes a top-level BAD_REQUEST (the UPDATE flushes at commit, `JpaTransactionManager` translates it to `DataIntegrityViolationException`, and `GraphQLExceptionAdvice` answers "Bad request"). The index and the replace must land together.

**D4: `UploadPurpose` has all six values in U2; logo purposes get no guard yet.** This makes the startup rule "every non-logo purpose has exactly one guard" meaningful, puts every PO limit in one reviewed table, and lets the V1 `CHECK` stay stable. No context arm maps to a logo purpose, so no logo row can be created through the API. A guard lookup on a logo purpose throws `IllegalStateException` (unreachable). U4 removes the exemption. Alternative rejected: three values now, then touching the enum, `CHECK` and startup rule again in U4.

**D5: `FileFormat.fromMime` matches the canonical type exactly; no aliases or normalization in U2.** Research §3.4 lowercases, strips parameters and maps `image/jpg`. But `uploadHeaders` is U3, so today the client PUTs `file.type` and S3 checks it against the signed `Content-Type`. Normalizing `image/jpg` to `image/jpeg` would mint a URL the client's own PUT fails with 403. Browsers report the canonical values and the client already rejects anything else (`W:src/lib/upload-validation.ts:5-16`), so nothing legitimate is lost. U3 adds normalization alongside `uploadHeaders`.

**D6: `ConfirmUploadResult` and `DeleteResourceResult` do not change in U2.** Review §3.2 adds `UploadTargetNotFoundError` and `UploadNotPermittedError` to them, but both need a guard check on a target that can fail, and U2's only generic purpose is the caller's own profile picture. C6 says do not declare states the service cannot produce. U4 adds them with the logo guards. So a non-uploader's `deleteResource` on a profile picture keeps top-level FORBIDDEN in U2.

**D7: The guard is request-time only.** Confirm paths keep the inline checks U1 added, with their domain errors (`GameNotInProgressError`, `ChatRoomReadOnlyError`; review §3.2). `UploadTargetDecision` stays free of action variants (review §4.3).

**D8: One `game_media:create` check.** `GameMediaServiceImpl.authorizeCreateAction` is private and the guard cannot inject that service. Task 3 extracts `GameMediaCreateCheck`, so confirm and request share one implementation. `GameCapabilityServiceImpl`'s batched flag stays as it is, pinned by existing parity tests.

**D9: Rate limit runs last, just before the write.** This matches `resolveUrl` and `addGameMediaLink`, where the limiter runs after authz and status. It meters minted URLs, so a user retrying an oversize file is not locked out.

**D10: `InvalidInputError` with `field: null` for target lifecycle** (review §3.2). Codes: `TARGET_NOT_ACCEPTING_MEDIA`, `TARGET_READ_ONLY`. `TARGET_ARCHIVED` arrives with U4.

**D11: New error types go in `G:errors.graphqls`,** beside `ResourceNotFoundError`, where `InvalidUploadContextError` is today (C12 places shared error types there). The generic types are the review's justified deviations from C2's `<X>NotFoundError` and C8's `Insufficient<Domain>RoleError`, and their SDL descriptions say why.

**D12: Filename extension checks are dropped** (review §4.5), so `FILE_EXTENSION_MISMATCH` does not exist.

**D13: `UploadRateLimiter` is a deliberate third copy of the per-user Bucket4j limiter shape** (the two-band builder in `ResolveUrlRateLimiterImpl.createBucketEntry` and the retry-after rounding in `UserIcalTokenController.java:35`). `resource` may not depend on `core`, and a shared helper in `common` would touch core and user, outside U2's scope. A shared helper is a separate chore. The PR's flagged list says so.

## Product-owner decisions needed

Execution does not stop for these. Each default is what the tasks implement.

| # | Decision | Recommended default | Where it lives |
|---|---|---|---|
| PO-U2-1 | `requestUpload` rate limit | **30 per minute and 200 per hour, per user, in memory.** Same two-band shape as `ResolveUrlRateLimiterImpl`. The game gallery uploads all selected files concurrently with no count cap, so a 31-file drop gets rate-limit errors on the excess | constants in `UploadRateLimiter` (Task 6) |
| PO-U2-2 | Does "MB" mean 1024² or 1000²? | **1024² (MiB)**, matching the client's `10 * 1024 * 1024` | `UploadPurpose` (Task 1), `upload-validation.ts` (Task W2) |
| PO-U2-3 | Group and league admins cannot upload game media: `game_media:create` omits them (`cerbos/policies/game_media.yaml:28-34`, U1 O8) | **Keep excluded.** The guard inherits this, and a policy change belongs in its own PR | no change |
| PO-U2-4 | Should a DM whose mutual follow has lapsed be refused before upload? | **No, refuse at send as today** (`MutualFollowRequiredError`). The cost is one wasted upload, cleaned up by the stale job. The review keeps this in `sendChatMessage` | `ChatMediaUploadGuard` (Task 3) |

## Verified facts (at `2846fb2f` / client `21c2659`)

Research predates U1, so each claim was re-checked. "Changed" means it no longer matches research.

| Claim | Status | Evidence |
|---|---|---|
| `requestUpload` shape validation | **Changed: shipped in U1.** No work here | `J:resource/controller/ResourceController.java:61`, `RequestUploadInputGraphQLDto.java:8-11` |
| Confirm primitives | **Changed:** `confirmAndLinkResource` is gone; `lockPendingUpload` + `verifyAndPromote` exist and take `ResourceOwnerType` | `ResourceServiceImpl.java:116-162`; callers `GameMediaServiceImpl.java:158`, `ChatMessageServiceImpl.java:246-247` |
| Non-uploader confirm is top-level FORBIDDEN | Holds on game and chat. On generic confirm the owner-entity check already answers not-found first | `canUserPerformActionStrict` at `ResourceServiceImpl.java:132-138`; `ResourceConfirmIntegrationTest.otherUsersPendingProfilePicture_…` |
| `deleteGameMedia` needs `deleteResource` | **Changed:** uses `deleteForOwningModule`. The purpose restriction cannot break it | `GameMediaServiceImpl.java:190` |
| Game media status set | **Changed:** shared constant with FINALIZED; the guard reads it | `GameMediaService.java:22` |
| `objectExists` throws on 404 | **Changed:** returns `false` | `S3StorageClient.java:71-84` |
| `User.profilePicture` is oldest | **Changed:** interim `getLast()`; two PERMANENT rows are normal during replace | `ResourceController.java:141-143` |
| No request-time target check | Holds | `ResourceController.java:69-79` |
| Filename in the key | Holds | `ResourceKeyGenerator.java:8-15` |
| `InvalidUploadContextError` | Holds. SDL at `G:errors.graphqls:184-186` and `G:resource.graphqls:177`. The client never names it | `W:src/app/[locale]/upload/actions.ts:54` selects `errorFragment` only |
| Client never names context input types | Holds; `__args` are inlined | `W:src/app/[locale]/upload/actions.ts:48-49` |
| LOCAL is dead | Holds. Touchpoints: three `ResourceServiceImpl` branches, `deleteLocalFile`, `ResourceStorageProperties.Local`, `application.yaml:72-73`. `S3StorageClient:23` and `S3Configuration:15,22` condition on a property `application.yaml:69` always sets | code |
| `getGameMedia` dead; soft-deleted chat media keeps its resource | Holds. **New:** `ResourceService.getResourcesByOwner` also has no caller; `resource_metadata:create` is never checked | grep; `ChatMessageServiceImpl.deleteMessage` |
| `RateLimitedError` is usable from resource | Yes, it lives in `common`. Core's `RateLimitExceededException` is not (resource may not depend on core) | `J:common/controller/dto/error/RateLimitedError.java` |
| `InvalidInputException` accepts a null field | Yes, but `GraphQLExceptionAdvice.java:111` does `Map.of("field", ex.getField(), …)`, which NPEs on null. `ResourceController` must catch it | code |
| Existing tests that `requestUpload` on a now-refused target | **New.** Seven tests seed via a stranger or a SCHEDULED/CANCELLED game; Task 4 migrates them | list in Task 4 |
| Client limits disagree with PO limits | **Yes, profile only.** Client allows GIF and 10 MB for profile pictures; PO says no GIF, 5 MB. Game and chat match | `W:src/lib/upload-validation.ts:5-27,41-45,60-68`, `W:messages/en.json:153-154` |
| `chat-room` / `chat-message` Cerbos kinds | Names use a hyphen; both `read` and `send` go to `chat_room_member` | `cerbos/policies/chat_room.yaml`, `chat_message.yaml:7,17-23` |

## Review Focus

Inputs the spec implies but its listed tests do not exercise. Most likely to bite first:

1. **Changing an avatar while one exists.** A second PERMANENT profile picture must stay legal until U3. Tests: `secondPermanentProfilePicture_sameOwner_isAllowedUntilU3` (Task 2), existing `avatarReplaceFlow_newestShown_oldDeletedAfterCommit`.
2. **Hostile filenames.** NUL makes Postgres reject the insert today, so a filename becomes INTERNAL_ERROR. Lone surrogates and bidi overrides also pass `@NotBlank`. Expect a stored sanitized name or a fallback, never a 500. Test: `filenameWithNulByte_isStoredSanitized_notInternalError` (Task 7).
3. **A stranger sends a bad file to a private game.** They must get the same answer as for a good file. Test: `strangerWithPdf_privateGame_getsTargetNotFound_notFileError` (Task 5).
4. **Repeated rejected attempts.** A user retrying an oversize file must not exhaust their limit. Test: `rejectedRequests_doNotConsumeRateLimit` (Task 6).
5. **Video declared as a profile picture.** `maxVideoBytes` is 0, so a wrong check order answers "too large". Expect `UNSUPPORTED_FILE_TYPE`. Test: `videoAsProfilePicture_isUnsupported_notTooLarge` (Task 5).

---

## Open issues (plan defaults; the owning task's reviewer confirms or overrides)

- **O1: `UserProfilePictureUploadContextInput.placeholder` stays** (review §3.1); only its doc changes.
- **O2: Rate-limit buckets never evict,** like `IcalTokenRateLimiter`. Keys are authenticated user ids, so the map is bounded by the user count.
- **O3: The bean-graph claim is static.** Task 4's first `@SpringBootTest` run is the proof, because it adds the `ResourceServiceImpl` → `UploadTargetGuards` edge.
- **O4: DB items, decided in Task 2.** `resource_metadata.user_id` gets `resource_metadata_user_idx` (`DB-R` "always"). `resource_metadata_key_idx` is deleted (no reader). `key` becomes `CONSTRAINT resource_metadata_key_uq UNIQUE (key)`, because two rows on one key would let deleting one destroy the other's bytes; it replaces the index, so there is no net write cost. `GameMediaRepositoryTest.insertResource` needs no key change (one caller, in `setUp`, rolled back per test); new Task 2 test rows need distinct keys.
- **O5: `S3Configuration`'s two conditions are removed with `S3StorageClient`'s.** The review names only the latter, but LOCAL removal makes all three meaningless and they differ only in which missing-bean error appears.

## File map

- **Create (main):**
  - `J:resource/domain/FileFormat.java`, `J:resource/domain/UploadPurpose.java`, `J:resource/domain/UploadFilenameSanitizer.java`
  - `J:resource/service/UploadTargetGuard.java`, `J:resource/service/UploadTargetDecision.java`
  - `J:resource/service/impl/UploadTargetGuards.java`, `J:resource/service/impl/UserProfilePictureUploadGuard.java`, `J:resource/service/impl/UploadRateLimiter.java`
  - `J:resource/service/exception/UploadTargetNotFoundException.java`, `UploadNotPermittedException.java`, `UploadRateLimitException.java`
  - `J:resource/controller/dto/error/UploadTargetNotFoundError.java`, `UploadNotPermittedError.java`
  - `J:core/service/impl/GameMediaCreateCheck.java`, `J:core/service/impl/GameMediaUploadGuard.java`
  - `J:notification/service/impl/ChatMediaUploadGuard.java`
- **Delete (main):** `J:resource/domain/ResourceOwnerType.java`, `J:resource/domain/ResourceStorageType.java`, `J:resource/controller/dto/error/InvalidUploadContextError.java`
- **Rename (main):** the three `*UploadContextGraphQLDto` records become `*UploadContextInputGraphQLDto`.
- **Modify (main):** `V1:`, `J:resource/**` (entity, repository, key generator, service, controller, `RequestUploadRequest`), `J:core/service/impl/GameMediaServiceImpl.java`, `J:notification/service/impl/ChatMessageServiceImpl.java`, `J:notification/controller/ChatMessageController.java`, `J:common/controller/dto/error/InvalidInputError.java`, `J:configuration/ResourceStorageProperties.java`, `J:configuration/S3Configuration.java`, `src/main/resources/application.yaml`, `G:resource.graphqls`, `G:errors.graphqls`, `G:schema.graphqls`.
- **Create (test):** `T:resource/domain/UploadPolicyTest.java`, `T:resource/domain/UploadFilenameSanitizerTest.java`, `T:resource/service/impl/UploadTargetGuardsTest.java`, `T:resource/service/impl/UserProfilePictureUploadGuardTest.java`, `T:resource/service/impl/UploadRateLimiterTest.java`, `T:resource/service/impl/ResourceServiceImplRequestUploadTest.java`, `T:core/service/impl/GameMediaUploadGuardTest.java`, `T:notification/service/impl/ChatMediaUploadGuardTest.java`, `T:integration/RequestUploadIntegrationTest.java`.
- **Modify (test):** `T:integration/UploadTestFixtures.java`, the three `T:integration/*Upload*`/`ResourceConfirm` suites, `T:resource/**`, `T:core/service/impl/GameMediaServiceImplTest.java`, `T:core/repository/GameMediaRepositoryTest.java`, `T:notification/service/impl/ChatMessageServiceImplTest.java`, `T:configuration/graphql/SchemaConventionsTest.java`.
- **Client:** see W-U2.

---

### Task 1: `FileFormat` and `UploadPurpose` policy table

**Seat:** none on its own; the `database-reviewer` seat on Task 2 reviews the enum values with the `CHECK`.

**Files:**
- Create: `J:resource/domain/FileFormat.java`, `J:resource/domain/UploadPurpose.java`
- Test: `T:resource/domain/UploadPolicyTest.java`

**Interfaces:**
- Produces: `enum FileFormat { JPEG, PNG, WEBP, GIF, MP4, QUICKTIME, WEBM }` with `String mimeType()`, `String extension()`, `Category category()`, nested `enum Category { IMAGE, VIDEO }`, and `static Optional<FileFormat> fromMime(String mimeType)` (exact canonical match, D5).

| Format | mimeType | extension | category |
|---|---|---|---|
| JPEG | `image/jpeg` | `jpg` | IMAGE |
| PNG | `image/png` | `png` | IMAGE |
| WEBP | `image/webp` | `webp` | IMAGE |
| GIF | `image/gif` | `gif` | IMAGE |
| MP4 | `video/mp4` | `mp4` | VIDEO |
| QUICKTIME | `video/quicktime` | `mov` | VIDEO |
| WEBM | `video/webm` | `webm` | VIDEO |

- Produces: `enum UploadPurpose` with `String keyPrefix()`, `boolean allows(FileFormat)`, `long maxBytes(FileFormat)` (by category), `boolean confirmedGenerically()`, `boolean isLogo()`.

| Purpose | keyPrefix | Formats | Image max | Video max | Generic confirm |
|---|---|---|---|---|---|
| USER_PROFILE_PICTURE | `user` | JPEG, PNG, WEBP | 5 MiB | 0 | yes |
| GAME_MEDIA | `game` | all seven | 10 MiB | 100 MiB | no |
| CHAT_MEDIA | `chat` | all seven | 10 MiB | 100 MiB | no |
| LEAGUE_LOGO | `league` | JPEG, PNG, WEBP | 2 MiB | 0 | yes |
| GROUP_LOGO | `group` | JPEG, PNG, WEBP | 2 MiB | 0 | yes |
| ORGANIZATION_LOGO | `organization` | JPEG, PNG, WEBP | 2 MiB | 0 | yes |

- [ ] **Step 1: Write the failing tests**

```java
// UploadPolicyTest
@Test void fromMime_acceptsEachCanonicalType() { /* all seven round-trip */ }
@ParameterizedTest @ValueSource(strings = {"image/jpg", "IMAGE/PNG", "image/png; charset=x", "image/svg+xml", "image/heic", "application/pdf", ""})
void fromMime_rejectsEverythingElse(String mime) { assertThat(FileFormat.fromMime(mime)).isEmpty(); }

@Test void profilePicture_allowsStillImagesOnly() { /* JPEG/PNG/WEBP true; GIF, MP4 false */ }
@Test void logos_allowStillImagesOnly() { /* same, all three logo purposes */ }
@Test void gameAndChat_allowEveryFormat() { /* EnumSource over FileFormat */ }
@Test void limits_matchProductDecision() {
  assertThat(USER_PROFILE_PICTURE.maxBytes(JPEG)).isEqualTo(5L * 1024 * 1024);
  assertThat(LEAGUE_LOGO.maxBytes(PNG)).isEqualTo(2L * 1024 * 1024);
  assertThat(GAME_MEDIA.maxBytes(WEBP)).isEqualTo(10L * 1024 * 1024);
  assertThat(CHAT_MEDIA.maxBytes(WEBM)).isEqualTo(100L * 1024 * 1024);
}
@Test void confirmedGenerically_isFalseOnlyForGameAndChat() { }
@Test void isLogo_isTrueOnlyForTheThreeLogoPurposes() { }
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.resource.domain.UploadPolicyTest"`. Expected: compile failure (`FileFormat` is not defined).
- [ ] **Step 3: Implement** the Interfaces above, with no callers yet. Limits are constructor arguments; keep the table in code (research §3.2: a policy change is a reviewed diff).
- [ ] **Step 4: Run the tests and verify they pass** (same command, plus `--tests "com.wilton.playground.ModularityTests"`). Expected: PASS.
- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/resource/domain src/test/java/com/wilton/playground/resource/domain
git commit -m "feat(resource): add FileFormat and UploadPurpose policy table" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 2: `purpose` column replaces `owner_type`; remove LOCAL storage (`uploadUrl: String!`)

**Seat:** `database-reviewer` for the V1 edit, the entity and the index (rules: `PG` Flyway conventions, `JPA` `@Enumerated(EnumType.STRING)`, O4). `design` for `uploadUrl: String!`.

**Files:**
- Modify `V1:1029-1047`:

```sql
CREATE TABLE resource_metadata
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('resource_metadata_seq'),
    purpose            TEXT        NOT NULL,
    owner_entity_id    BIGINT      NOT NULL,
    user_id            BIGINT      NOT NULL REFERENCES playground_user (id),
    filename           TEXT        NOT NULL,
    key                TEXT        NOT NULL,
    size               BIGINT      NOT NULL DEFAULT 0,
    mime_type          TEXT        NOT NULL,
    resource_status    TEXT        NOT NULL,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    created_by         BIGINT,
    last_modified_by   BIGINT,

    CONSTRAINT resource_metadata_key_uq UNIQUE (key),
    CONSTRAINT resource_metadata_purpose_chk CHECK (purpose IN
        ('USER_PROFILE_PICTURE','GAME_MEDIA','CHAT_MEDIA','LEAGUE_LOGO','GROUP_LOGO','ORGANIZATION_LOGO')),
    CONSTRAINT resource_metadata_status_chk CHECK (resource_status IN ('REQUESTED','PERMANENT'))
);

CREATE INDEX resource_metadata_owner_idx ON resource_metadata (purpose, owner_entity_id);
CREATE INDEX resource_metadata_cleanup_idx ON resource_metadata (resource_status, created_date);
CREATE INDEX resource_metadata_user_idx ON resource_metadata (user_id);
```

  The cleanup index stays. `resource_metadata_key_idx` (`V1:1049`) is deleted: it has no reader, and `resource_metadata_key_uq` replaces it. No partial unique index (D3). `resource_metadata_status_chk` has the same rationale as the purpose `CHECK`.
- Modify `V1:` after `game_media` (`V1:1082`), because `game_media.resource_id` is an unindexed FK with `ON DELETE CASCADE` into `resource_metadata` (every `resource_metadata` delete would seq-scan `game_media`), and `game_media.user_id` has the same gap:

```sql
CREATE INDEX game_media_user_idx ON game_media (user_id);
CREATE INDEX game_media_resource_idx ON game_media (resource_id) WHERE resource_id IS NOT NULL;
```

- Modify `J:resource/domain/ResourceMetadata.java`: `ownerType` → `@NotNull @Enumerated(EnumType.STRING) @Column(name = "purpose") UploadPurpose purpose`; remove `storageType`; update the `@Index` at `:25` to `"purpose, owner_entity_id"`; add `@Index(name = "resource_metadata_user_idx", columnList = "user_id")` for parity with the other annotations. Javadoc on `ownerEntityId`: "USER_PROFILE_PICTURE: user id. GAME_MEDIA: game id. CHAT_MEDIA: chat room id while REQUESTED, chat message id once PERMANENT, so any CHAT_MEDIA read must filter on status. Logos: league, group or organization id."
- Delete `ResourceOwnerType.java`, `ResourceStorageType.java`.
- Modify `J:resource/repository/ResourceMetadataRepository.java`: rename the two finders. Rename the stale-cleanup finder `findByResourceStatusAndCreatedDateBefore` to `findWithLockByResourceStatusAndCreatedDateBefore` and annotate it `@Lock(LockModeType.PESSIMISTIC_WRITE)` (update its two callers in `cleanupStaleResources`). Without the lock, a confirm that promotes a row between the cleanup's read and its `DELETE ... WHERE id = ?` loses the promoted row (the DELETE re-checks only `id`), and the FK cascade removes the new `game_media` row. With the lock, a waiter re-evaluates `resource_status` and skips promoted rows, and a later confirm finds nothing to lock. Waits stay bounded by the 10 s `lock_timeout`; a timeout fails that night's job and the next run retries. S3 deletion stays before the DELETE, since the lock keeps confirm out.
- Modify `J:resource/domain/ResourceKeyGenerator.java`: `generateKey(UploadPurpose purpose, Long ownerId, String filename)`, using `purpose.keyPrefix()`. The filename leaves in Task 7.
- Modify `J:resource/service/dto/RequestUploadRequest.java`: `record RequestUploadRequest(UploadPurpose purpose, Long targetId, String filename, String mimeType, long size)`.
- Modify `J:resource/service/ResourceService.java`: signatures below; delete every LOCAL sentence from the Javadoc (`:17-24`, `:37-43`, `:51-52`, `:104-107`).
- Modify `J:resource/service/impl/ResourceServiceImpl.java`:
  - constructor loses `PlaygroundConfigurationProperties`
  - `requestUpload` always presigns
  - `verifyAndPromote` keeps only the S3 branch
  - `generateDownloadUrl` keeps only the S3 branch
  - `deleteBackingFileAfterCommit` calls `s3StorageClient.deleteObject(key)`
  - `deleteBackingFiles` collects keys and calls `deleteObjects`
  - remove `deleteBackingFile`, `deleteLocalFile` and the `java.nio`/`IOException` imports
  - `getGameMedia` filters `root.get("purpose")` with `UploadPurpose.GAME_MEDIA`
- Modify `J:resource/controller/ResourceController.java`: map arms to `USER_PROFILE_PICTURE`/`GAME_MEDIA`/`CHAT_MEDIA`; drop `ResourceStorageType.REMOTE`; `resolveProfilePictures` and `fetchResourcesByOwners` take `UploadPurpose`.
- Modify `J:core/service/impl/GameMediaServiceImpl.java:158` (`UploadPurpose.GAME_MEDIA`).
- Modify `J:notification/service/impl/ChatMessageServiceImpl.java:247` and `J:notification/controller/ChatMessageController.java:217,239` (`UploadPurpose.CHAT_MEDIA`).
- Modify `J:configuration/ResourceStorageProperties.java`: remove `Local`. Modify `src/main/resources/application.yaml:72-73`: remove `local:`.
- Modify `J:resource/service/S3StorageClient.java:23` and `J:configuration/S3Configuration.java:15,22`: remove `@ConditionalOnProperty` and the imports (O5).
- Modify `G:resource.graphqls`: `:9` becomes `# Backend-only concerns (purpose, resourceStatus) are not`; `:132-135` becomes `"""Presigned PUT URL. Client uploads file bytes directly to this URL."""` / `uploadUrl: String!`.
- Test (mechanical): `T:resource/service/impl/ResourceServiceImplConfirmTest.java`, `ResourceServiceImplDeleteTest.java`, `ResourceServiceImplGameMediaTest.java` (constructor, purpose), `T:core/service/impl/GameMediaServiceImplTest.java`, `T:notification/service/impl/ChatMessageServiceImplTest.java`, `T:core/repository/GameMediaRepositoryTest.java:438-442` (column changes only, no key change; `insertResource` stores `'ACTIVE'`, which is not a `ResourceStatus` and now violates `resource_metadata_status_chk`, so it becomes `'PERMANENT'`), `T:resource/repository/ResourceMetadataRepositoryTest.java:30-31`, `T:league/competition/repository/LeagueGameIndexCoverageTest.java` (see the Step 1 guard edit), `T:integration/UploadTestFixtures.java`, `T:integration/ChatMediaUploadIntegrationTest.java:95,101,147`.

**Interfaces:**
- Consumes: Task 1 `UploadPurpose`.
- Produces, on `ResourceMetadata`: `UploadPurpose getPurpose()`, `setPurpose(UploadPurpose)`.
- Produces, on `ResourceMetadataRepository`: `findByPurposeAndOwnerEntityIdAndResourceStatus(UploadPurpose, Long, ResourceStatus, ScrollPosition, Limit, Sort)` and `findByPurposeAndOwnerEntityIdInAndResourceStatus(UploadPurpose, Collection<Long>, ResourceStatus, ScrollPosition, Limit, Sort)`.
- Produces, on `ResourceService`:
  - `ResourceMetadata lockPendingUpload(Long resourceId, UploadPurpose expectedPurpose, Long expectedOwnerEntityId, PlaygroundPrincipal principal)`
  - `Window<ResourceMetadata> getResourcesByOwner(UploadPurpose purpose, Long ownerEntityId, Scrollable scrollable)`
  - `Window<ResourceMetadata> getResourcesByOwners(UploadPurpose purpose, Collection<Long> ownerEntityIds, Scrollable scrollable)`
- Produces (test support): `UploadTestFixtures.purpose(String resourceId)` replaces `ownerType`.
- `ResourceServiceImpl` constructor after this task: `(ResourceMetadataRepository, S3StorageClient, PlaygroundUserRepository, PermissionService)`.

- [ ] **Step 1: Write the failing tests**

```java
// ResourceMetadataRepositoryTest (uses the purpose column; update the native insert).
// setUp already uses key 'uploads/f.bin', so every row a test adds needs a distinct key (key is UNIQUE).
// Use a shared helper taking (purpose, owner, status, key).
@Test void purposeCheck_rejectsUnknownValue() { /* native insert with purpose 'NOPE' → assertThatThrownBy(...flush...).isInstanceOf(PersistenceException.class) */ }
@ParameterizedTest @EnumSource(UploadPurpose.class)
void purposeCheck_acceptsEveryEnumValue(UploadPurpose purpose) { /* insert one row per enum value; flush; no exception (pins the enum to the CHECK, D4) */ }
@Test void findByPurposeAndOwnerEntityIdIn_matchesPurposeOnly() { /* USER_PROFILE_PICTURE and GAME_MEDIA rows, same owner id, both PERMANENT → one returned */ }
@Test void secondPermanentProfilePicture_sameOwner_isAllowedUntilU3() { /* two PERMANENT USER_PROFILE_PICTURE rows for one owner (distinct keys) insert without error. U3 deletes this test (D3) */ }
@Test void chatMediaRequestedRow_withRoomIdEqualToMessageId_isNotReturnedAsPermanent() { /* REQUESTED CHAT_MEDIA row with owner_entity_id = room id N, queried as PERMANENT for message id N → empty */ }
@Test void staleCleanupFinder_takesPessimisticWriteLock() { /* the finder returns REQUESTED rows older than the threshold; the @Lock annotation is present on the method (reflection) */ }
@Test void duplicateKey_isRejected() { /* two rows with one key → flush throws (resource_metadata_key_uq) */ }

// LeagueGameIndexCoverageTest: extend the FK guard to the new tables. It fails before the DDL on
// resource_metadata.user_id, game_media.user_id and game_media.resource_id (game_media.game_id already passes).
//   and c.conrelid in ('game'::regclass, 'game_result'::regclass, 'game_result_audit'::regclass,
//                      'resource_metadata'::regclass, 'game_media'::regclass)

// SchemaConventionsTest: new @Nested class UploadSchema
@Test void uploadUrlIsNonNull() {
  GraphQLObjectType type = graphQlSource.schema().getObjectType("RequestUploadResponse");
  assertThat(GraphQLTypeUtil.simplePrint(type.getFieldDefinition("uploadUrl").getType())).isEqualTo("String!");
}
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.resource.repository.ResourceMetadataRepositoryTest" --tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest" --tests "com.wilton.playground.league.competition.repository.LeagueGameIndexCoverageTest"`. Expected: compile failure (`findByPurpose…` and `setPurpose` are not defined) until Step 3.
- [ ] **Step 3: Implement** the Files list. `ddl-auto: validate` (`application.yaml:20`) checks tables and columns only, not indexes or `CHECK`s (so `@Index` is decorative). A green integration run proves the columns agree; the pg_catalog FK guard in `LeagueGameIndexCoverageTest` covers the indexes.
- [ ] **Step 4: Run the tests and verify they pass.** Run: `./gradlew test --tests "com.wilton.playground.resource.*" --tests "com.wilton.playground.core.service.impl.GameMediaServiceImplTest" --tests "com.wilton.playground.core.repository.GameMediaRepositoryTest" --tests "com.wilton.playground.notification.service.impl.ChatMessageServiceImplTest" --tests "com.wilton.playground.integration.ResourceConfirmIntegrationTest" --tests "com.wilton.playground.integration.GameMediaUploadIntegrationTest" --tests "com.wilton.playground.integration.ChatMediaUploadIntegrationTest" --tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest" --tests "com.wilton.playground.league.competition.repository.LeagueGameIndexCoverageTest" --tests "com.wilton.playground.ModularityTests"`. Expected: PASS, including `avatarReplaceFlow_newestShown_oldDeletedAfterCommit`.
- [ ] **Step 5: Commit**

```bash
git add -A src/main/java/com/wilton/playground src/main/resources src/test/java/com/wilton/playground
git commit -m "refactor(resource): store UploadPurpose in place of owner and storage type; remove LOCAL storage" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 3: `UploadTargetGuard` SPI, three guards and the startup check

**Seat:** none (no SDL, no schema). A `design` read of the sealed decision is welcome but not required.

**Files:**
- Create: `J:resource/service/UploadTargetGuard.java`, `J:resource/service/UploadTargetDecision.java`, `J:resource/service/impl/UploadTargetGuards.java`, `J:resource/service/impl/UserProfilePictureUploadGuard.java`
- Create: `J:core/service/impl/GameMediaCreateCheck.java`, `J:core/service/impl/GameMediaUploadGuard.java`
- Create: `J:notification/service/impl/ChatMediaUploadGuard.java`
- Modify: `J:core/service/impl/GameMediaServiceImpl.java`. Add a `GameMediaCreateCheck` constructor parameter (last). `authorizeCreateAction` (`:400-415`) becomes `if (!gameMediaCreateCheck.allows(game, principal)) { logDenied(...); throw new AccessDeniedException(...); }`.
- Test: `T:resource/service/impl/UploadTargetGuardsTest.java`, `T:resource/service/impl/UserProfilePictureUploadGuardTest.java`, `T:core/service/impl/GameMediaUploadGuardTest.java`, `T:notification/service/impl/ChatMediaUploadGuardTest.java`, `T:core/service/impl/GameMediaServiceImplTest.java:120` (constructor: pass `new GameMediaCreateCheck(permissionService, gameParticipantUserIdResolver, gameOwnershipResolver)`, so no stub changes), `T:integration/ResourceConfirmIntegrationTest.java`

**Interfaces:**
- Consumes: Task 1 `UploadPurpose`; existing `GameService.isReadable(Game, PlaygroundPrincipal)`, `GameMediaService.MEDIA_ADD_STATUSES`.
- Produces:

```java
// J:resource/service/UploadTargetGuard.java (resource :: service, implemented downstream like GameFinalizationHook)
public interface UploadTargetGuard {
    Set<UploadPurpose> purposes();
    /** C2 order: load, read, action, lifecycle. Logs its own denial. Never throws for a denial. */
    UploadTargetDecision check(UploadPurpose purpose, Long targetId, PlaygroundPrincipal principal);
}

// J:resource/service/UploadTargetDecision.java
public sealed interface UploadTargetDecision {
    record Allowed() implements UploadTargetDecision {}
    record NotFound() implements UploadTargetDecision {}   // missing or unreadable, indistinguishable (C2)
    record Denied() implements UploadTargetDecision {}     // readable, action refused
    record Unavailable(String code) implements UploadTargetDecision {} // lifecycle
}
```

- Produces: `@Component public class UploadTargetGuards`, constructor `(List<UploadTargetGuard> guards)`, method `UploadTargetGuard forPurpose(UploadPurpose purpose)`.
  - Constructor throws `IllegalStateException` naming the purpose when two guards claim it, or when a purpose with `!isLogo()` has none.
  - `forPurpose` throws `IllegalStateException` when no guard exists (logo purposes in U2).
- Produces: `@Component public class GameMediaCreateCheck`, constructor `(PermissionService, GameParticipantUserIdResolver, GameOwnershipResolver)`, method `boolean allows(Game game, PlaygroundPrincipal principal)`. Body moved verbatim from `authorizeCreateAction`.
- Guard behaviour:

| Guard | `purposes()` | Constructor | Check order |
|---|---|---|---|
| `UserProfilePictureUploadGuard` | `USER_PROFILE_PICTURE` | none | `targetId.equals(principal.id())` → `Allowed`, else `NotFound` (unreachable through the API, since the controller always passes `principal.id()`; no log) |
| `GameMediaUploadGuard` | `GAME_MEDIA` | `GameRepository, GameService, GameMediaCreateCheck` | `findById` empty → `NotFound`; `!isReadable` → `NotFound` (log `READ`/`NOT_FOUND`); `!allows` → `Denied` (log `CREATE`/`DENIED`); status not in `MEDIA_ADD_STATUSES` → `Unavailable("TARGET_NOT_ACCEPTING_MEDIA")`; else `Allowed` |
| `ChatMediaUploadGuard` | `CHAT_MEDIA` | `ChatRoomRepository, ChatRoomMemberRepository, PermissionService` | `findById` empty → `NotFound`; `chat-room:read` denied → `NotFound` (log `READ`/`NOT_FOUND`); `chat-message:send` denied → `Denied` (log `SEND`/`DENIED`); `getReadOnlyAt() != null` → `Unavailable("TARGET_READ_ONLY")`; else `Allowed` |

Both chat checks stay (C2 order, and they survive a policy change, at one extra Cerbos call per upload). Under today's policies the `Denied` branch is unreachable: `chat-room:read` and `chat-message:send` both resolve to `chat_room_member` (`cerbos/policies/chat_room.yaml`, `chat_message.yaml`), so the second check never fails and `chat.media.errors.notPermitted` cannot appear.

The chat guard loads the member list once and reuses it for both checks, built as `ResourceAttributeEnrichers.chatRoomMemberList(members, m -> m.getUser().getId(), ChatRoomMember::getRole)`, mirroring `ChatMessageServiceImpl.chatRoomEnricher`. Use `SecurityUtil.canUserPerformAction`, not the strict variant. The DM mutual-follow gate stays in `sendChatMessage` (PO-U2-4). These are `CheckResources` checks, not plans (`CB` "Write vs Read Authorization").

- [ ] **Step 1: Write the failing tests**

```java
// UploadTargetGuardsTest (stub guards built with a small test helper)
@Test void oneGuardPerNonLogoPurpose_builds() { /* assertThat(guards.forPurpose(p)) is the stub guard for each of the three non-logo purposes */ }
@Test void missingGuard_failsStartup_namingThePurpose() { /* no CHAT_MEDIA guard → ISE message contains "CHAT_MEDIA" */ }
@Test void twoGuardsForOnePurpose_failsStartup_namingThePurpose() { }
@Test void logoPurposeWithoutGuard_isTolerated_butLookupThrows() { /* forPurpose(LEAGUE_LOGO) → IllegalStateException */ }

// UserProfilePictureUploadGuardTest
@Test void ownId_isAllowed() { }
@Test void otherId_isNotFound() { }

// GameMediaUploadGuardTest (@Mock GameRepository, GameService, GameMediaCreateCheck)
@Test void missingGame_isNotFound() { }
@Test void unreadableGame_isNotFound_beforeCreateCheck() { /* verifyNoInteractions(createCheck) */ }
@Test void createDenied_isDenied_evenOnScheduledGame() { /* authz before lifecycle */ }
@ParameterizedTest @EnumSource(GameStatus.class)
void participant_isAllowedExactlyInMediaAddStatuses(GameStatus status) {
  // MEDIA_ADD_STATUSES.contains(status) ? Allowed : Unavailable("TARGET_NOT_ACCEPTING_MEDIA")
}

// ChatMediaUploadGuardTest (@Mock repositories, PermissionService; real enrichers)
@Test void missingRoom_isNotFound() { }
@Test void nonMember_isNotFound_beforeReadOnlyCheck() { /* read-only room, read denied → NotFound */ }
@Test void sendDenied_isDenied() { }
@Test void readOnlyRoom_isUnavailable() { /* Unavailable("TARGET_READ_ONLY") */ }
@Test void member_isAllowed() { }
@Test void readChecksChatRoom_sendChecksChatMessage() { /* resource kinds "chat-room" and "chat-message" */ }

// ResourceConfirmIntegrationTest: full context, so this proves the three guards are wired
@Autowired private UploadTargetGuards uploadTargetGuards;
@ParameterizedTest @EnumSource(value = UploadPurpose.class, names = {"USER_PROFILE_PICTURE", "GAME_MEDIA", "CHAT_MEDIA"})
void everyNonLogoPurposeHasAGuardInTheRealContext(UploadPurpose purpose) {
  assertThat(uploadTargetGuards.forPurpose(purpose).purposes()).contains(purpose);
}
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.resource.service.impl.UploadTargetGuardsTest" --tests "com.wilton.playground.resource.service.impl.UserProfilePictureUploadGuardTest" --tests "com.wilton.playground.core.service.impl.GameMediaUploadGuardTest" --tests "com.wilton.playground.notification.service.impl.ChatMediaUploadGuardTest"`. Expected: compile failure (`UploadTargetGuards` is not defined).
- [ ] **Step 3: Implement** the Interfaces above. Nothing calls the guards yet, so behaviour is unchanged.
- [ ] **Step 4: Run the tests and verify they pass.** Use the Step 2 command, plus `--tests "com.wilton.playground.core.service.impl.GameMediaServiceImplTest" --tests "com.wilton.playground.integration.ResourceConfirmIntegrationTest" --tests "com.wilton.playground.integration.GameMediaUploadIntegrationTest" --tests "com.wilton.playground.ModularityTests"`. Expected: PASS.
- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/resource/service src/main/java/com/wilton/playground/core/service/impl src/main/java/com/wilton/playground/notification/service/impl src/test/java/com/wilton/playground/resource/service src/test/java/com/wilton/playground/core/service/impl src/test/java/com/wilton/playground/notification/service/impl src/test/java/com/wilton/playground/integration/ResourceConfirmIntegrationTest.java
git commit -m "feat(resource): add UploadTargetGuard SPI with self, game and chat guards and a startup check" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 4: `requestUpload` authorizes its target; SDL errors and `…Input` renames

**Seat:** `design` for all SDL here. Grounding: `GQL:77` (input suffix), `SD:130-147` (`@oneOf`), C1, C2 step 2, C6, C8, C9, C12, `SEC:129`.

**Files:**
- Create: `J:resource/service/exception/UploadTargetNotFoundException.java`, `UploadNotPermittedException.java`
- Create: `J:resource/controller/dto/error/UploadTargetNotFoundError.java`, `UploadNotPermittedError.java`
- Delete: `J:resource/controller/dto/error/InvalidUploadContextError.java`
- Rename: `UserProfilePictureUploadContextGraphQLDto` → `UserProfilePictureUploadContextInputGraphQLDto`, `GameMediaUploadContextGraphQLDto` → `GameMediaUploadContextInputGraphQLDto`, `ChatMediaUploadContextGraphQLDto` → `ChatMediaUploadContextInputGraphQLDto`; update `UploadContextInputGraphQLDto.java`.
- Modify: `J:resource/service/impl/ResourceServiceImpl.java`: `requestUpload` starts with the guard switch; add `UploadTargetGuards` to the constructor.
- Modify: `J:resource/controller/ResourceController.java:60-95`: see Interfaces.
- Modify `G:resource.graphqls`:
  - `:87-89`: `Identifies what entity the resource will be attached to. The purpose it implies sets which file types and sizes are accepted.`
  - `:101-103`: arms use the new type names
  - `:108-121`: rename the three inputs; `placeholder` doc becomes `Unused; present because input objects need one field.`
  - `:177`: `union RequestUploadResult = RequestUploadResponse | InvalidInputError | UploadTargetNotFoundError | UploadNotPermittedError`
- Modify: `J:common/controller/dto/error/InvalidInputError.java` (`messageFor`, see Interfaces)
- Modify `G:errors.graphqls`: in the `Error` doc comment, change "reports server-only field rules" to "reports server-only input and target-state rules". Replace the `InvalidInputError` doc and `field` doc with:

```graphql
"""A rule only the server can check was broken, on an input field or on the mutation's target."""
type InvalidInputError implements Error {
  message: String!
  """Input field path. Null when the rule is about the target or spans fields."""
  field: String
```

  (keep the existing `code` field as is). Then, at `:184-186`, replace `InvalidUploadContextError` with:

```graphql
"""
The upload target does not exist or is not visible to the caller. One generic type because the resource
module cannot build per-domain not-found errors. Echoes only the id the caller supplied.
"""
type UploadTargetNotFoundError implements Error {
  message: String!
  targetId: ID!
}

"""
The caller can see the upload target but may not upload to it. Named for the target rather than a role
domain because it spans games and chat rooms.
"""
type UploadNotPermittedError implements Error & AuthorizationError {
  message: String!
}
```

- Modify: `T:integration/UploadTestFixtures.java`, the migrated tests below, `T:resource/controller/ResourceControllerGraphQlTest.java:84,100-125`, `T:resource/service/impl/ResourceServiceImpl{Confirm,Delete,GameMedia}Test.java` (constructor), `T:configuration/graphql/SchemaConventionsTest.java`
- Create: `T:integration/RequestUploadIntegrationTest.java`, `T:resource/service/impl/ResourceServiceImplRequestUploadTest.java`

**Interfaces:**
- Consumes: Task 3 `UploadTargetGuards.forPurpose`, `UploadTargetDecision`.
- Produces: `UploadTargetNotFoundException(Long targetId)`, with `getTargetId()` and message `"Upload target not found"`. `UploadNotPermittedException()`, with message `"You cannot upload to this target"`. Both extend `RuntimeException`.
- Produces: `record UploadTargetNotFoundError(String message, Long targetId)`, `record UploadNotPermittedError(String message)`. The names let C9's default resolver find them.
- Changes `ResourceServiceImpl.requestUpload`, first statement:

```java
switch (uploadTargetGuards.forPurpose(request.purpose()).check(request.purpose(), request.targetId(), principal)) {
    case UploadTargetDecision.Allowed _ -> {}
    case UploadTargetDecision.NotFound _ -> throw new UploadTargetNotFoundException(request.targetId());
    case UploadTargetDecision.Denied _ -> throw new UploadNotPermittedException();
    case UploadTargetDecision.Unavailable unavailable -> throw new InvalidInputException(null, unavailable.code());
}
```

- Changes `ResourceController.requestUpload`: the context mapping becomes a private `RequestUploadRequest toRequest(RequestUploadInputGraphQLDto input, PlaygroundPrincipal principal)` with no dead `else`, since graphql-java enforces `@oneOf` before the resolver. Catches: `InvalidInputException` → `InvalidInputError.from(e)`; `UploadTargetNotFoundException` → `new UploadTargetNotFoundError(e.getMessage(), e.getTargetId())`; `UploadNotPermittedException` → `new UploadNotPermittedError(e.getMessage())`. Remove the `IllegalArgumentException` catch.
- Changes `InvalidInputError.messageFor`: add `"TARGET_NOT_ACCEPTING_MEDIA" -> "Media can't be added to this game right now."` and `"TARGET_READ_ONLY" -> "This conversation is read-only."`.
- Test support for the read-only room tests: the rooms these suites create via `createGroupChat` have `room_type = 'GROUP'`, and `V1:1747-1748` `chat_room_read_only_by_type CHECK (read_only_at IS NULL OR room_type IN ('LEAGUE', 'CASUAL_GROUP'))` rejects `read_only_at` on them. Create the room with `createGroup`, find it with an `onlyChatRoomId(admin)` helper copied from `T:integration/ChatRoomViewerCanIntegrationTest.java` (or call `archiveGroup` and wait as `awaitSendMessageFalse` does).
- Produces (test support): `String UploadTestFixtures.seedPendingUpload(String purpose, Long ownerEntityId, Long uploaderId, String mimeType)`. JDBC `insert … returning id` with `resource_status = 'REQUESTED'`, `user_id = created_by = uploaderId`, a random `key`, filename `f.png`, size 1024. It exists because the confirm paths must still be tested for rows that lost access after the request.

Migrate these existing tests from `requestUpload` to `seedPendingUpload`, because the guard now refuses their setup. Assertions do not change.

| Test | Why the request is now refused |
|---|---|
| `GameMediaUploadIntegrationTest.nonParticipant_publicGame_forbidden_noGameMediaRow_resourceStaysRequested` | stranger: `UploadNotPermittedError` |
| `GameMediaUploadIntegrationTest.stranger_privateGame_returnsGameNotFoundError` | stranger: `UploadTargetNotFoundError` |
| `GameMediaUploadIntegrationTest.confirmGameMediaUpload_scheduledGame_thenStarted_retrySucceeds` | SCHEDULED |
| `GameMediaUploadIntegrationTest.cancelledGame_returnsGameNotInProgressError` | CANCELLED |
| `GameMediaUploadIntegrationTest.confirmGameMediaUpload_gameDeletedAfterRequest_returnsGameNotFoundError` | SCHEDULED |
| `ResourceConfirmIntegrationTest.gameMediaResource_onConfirmUpload_…` | SCHEDULED |
| `ChatMediaUploadIntegrationTest.gameMediaResource_viaSendChatMessage_…` | SCHEDULED |

- [ ] **Step 1: Write the failing tests**

```java
// ResourceServiceImplRequestUploadTest (mock UploadTargetGuards returning a stub guard; S3StorageClient mock)
@Test void guardRunsBeforeAnyWrite() { /* InOrder: guard.check → repo.save → s3.generatePresignedUploadUrl */ }
@Test void notFound_throwsTargetNotFound_noWrite() { /* verify(repo, never()).save(any()); verifyNoInteractions(s3) */ }
@Test void denied_throwsNotPermitted_noWrite() { }
@Test void unavailable_throwsInvalidInput_withNullField() { /* field null, code from decision */ }

// ResourceControllerGraphQlTest
@Test void requestUpload_userProfilePicture_targetsThePrincipal() { /* ArgumentCaptor: purpose USER_PROFILE_PICTURE, targetId principal.id() */ }
@Test void requestUpload_gameMedia_targetsTheGame() { }
@Test void requestUpload_chatMedia_targetsTheRoom() { }
@Test void requestUpload_targetNotFound_returnsErrorWithTargetId() { /* __typename, targetId "5" */ }
@Test void requestUpload_notPermitted_isAnAuthorizationError() { /* selected through ... on AuthorizationError { message } */ }
@Test void requestUpload_invalidInput_returnsFieldAndCode() { /* field null, code TARGET_READ_ONLY */ }
@Test void requestUpload_twoContextArms_rejectedBeforeTheResolver() { /* verify(resourceService, never()).requestUpload(any(), any()) */ }

// RequestUploadIntegrationTest (real Cerbos)
@Test void participant_inProgressGame_getsUrl() { }
@Test void owner_finalizedGame_getsUrl() { }
@Test void stranger_publicGame_returnsUploadNotPermittedError_noRow() { }
@Test void unknownGame_andUnreadablePrivateGame_returnIdenticalErrors() { /* same __typename and message; targetId echoes the input */ }
@Test void participant_scheduledGame_returnsInvalidInputError() { /* field null, code TARGET_NOT_ACCEPTING_MEDIA */ }
@Test void nonMember_chatMedia_returnsUploadTargetNotFoundError() { }
@Test void member_readOnlyRoom_returnsInvalidInputError() {
  // Room must be CASUAL_GROUP or LEAGUE (V1 chat_room_read_only_by_type). Create it with createGroup, find it
  // with onlyChatRoomId(admin) as ChatRoomViewerCanIntegrationTest does, then
  // jdbc: update chat_room set read_only_at = now() where id = ?
  // The group creator is the member. Code TARGET_READ_ONLY.
}
@Test void nonMember_readOnlyRoom_returnsUploadTargetNotFoundError() { /* same setup; a provisioned non-member never learns the room is read-only */ }
@Test void refusedRequest_presignsNothing() { /* verify(s3Presigner, never()).presignPutObject(any(PutObjectPresignRequest.class)) */ }

// SchemaConventionsTest.UploadSchema
@Test void requestUploadResult_hasExactlyTheDeclaredMembers() { }
@Test void invalidUploadContextErrorIsGone() { /* schema.getType(...) is null */ }
@Test void uploadContextInputsEndInInput() { /* every member type of UploadContextInput ends in "Input" */ }
@Test void uploadNotPermittedError_isAnAuthorizationError() { }
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.resource.service.impl.ResourceServiceImplRequestUploadTest" --tests "com.wilton.playground.resource.controller.ResourceControllerGraphQlTest" --tests "com.wilton.playground.integration.RequestUploadIntegrationTest" --tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest"`. Expected: compile failure; after temporary stubs, `stranger_publicGame…` gets `RequestUploadResponse` and the schema tests fail.
- [ ] **Step 3: Implement** the Files list and migrate the listed tests.
- [ ] **Step 4: Run the tests and verify they pass.** Use the Step 2 command, plus `--tests "com.wilton.playground.integration.GameMediaUploadIntegrationTest" --tests "com.wilton.playground.integration.ResourceConfirmIntegrationTest" --tests "com.wilton.playground.integration.ChatMediaUploadIntegrationTest" --tests "com.wilton.playground.resource.*" --tests "com.wilton.playground.ModularityTests"`. Expected: PASS.
- [ ] **Step 5: Commit**

```bash
git add -A src/main/java/com/wilton/playground/resource src/main/java/com/wilton/playground/common/controller/dto/error/InvalidInputError.java src/main/resources/graphql src/test/java/com/wilton/playground
git commit -m "feat(resource): authorize requestUpload targets with typed errors; rename context inputs; drop InvalidUploadContextError" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 5: Declared file type and size at request time (D1)

**Seat:** `design` for the codes and the `requestUpload` doc (C1 "server-only argument rules").

**Files:**
- Modify: `J:resource/service/impl/ResourceServiceImpl.java`: after the guard switch, resolve the format.
- Modify: `J:common/controller/dto/error/InvalidInputError.java`
- Modify: `G:schema.graphqls:691-693`
- Modify: `G:resource.graphqls` (limits on the three context arms, see Interfaces)
- Test: `T:resource/service/impl/ResourceServiceImplRequestUploadTest.java`, `T:integration/RequestUploadIntegrationTest.java`

**Interfaces:**
- Consumes: Task 1 `FileFormat.fromMime`, `UploadPurpose.allows`, `maxBytes`.
- Changes `ResourceServiceImpl`: `private static FileFormat acceptedFormat(RequestUploadRequest request)`:
  1. `FileFormat.fromMime(request.mimeType()).filter(request.purpose()::allows)`, else `new InvalidInputException("mimeType", "UNSUPPORTED_FILE_TYPE")`.
  2. `request.size() > purpose.maxBytes(format)` → `new InvalidInputException("size", "FILE_TOO_LARGE")`. The limit is inclusive.
- Changes `InvalidInputError.messageFor`: `"UNSUPPORTED_FILE_TYPE" -> "This file type can't be uploaded here."`, `"FILE_TOO_LARGE" -> "This file is too large."`.
- Test support (Tasks 5-7): `RequestUploadIntegrationTest.request(tester, contextLiteral, filename, mimeType, size)` sends `$input` as a variable and returns `__typename`, `field` and `code`. `UploadTestFixtures.requestUpload` hardcodes `f.bin` and size 1024, inlines values and extracts `resourceId`, so it cannot serve the negative-path tests or carry a NUL.
- SDL limits (`SD:238`): the client's allowlist is otherwise a stale copy and nothing in the schema states the real one. On the context arms in `G:resource.graphqls`: `userProfilePicture` doc "JPEG, PNG or WebP, up to 5 MiB."; `gameMedia` and `chatMedia` docs "JPEG, PNG, WebP or GIF up to 10 MiB; MP4, MOV or WebM up to 100 MiB." Add these to the Task 5 `G:resource.graphqls` edit.
- SDL doc on `requestUpload`:

```graphql
"""
Request a presigned upload URL. Phase 1 of the upload flow.
Checks the target first: UploadTargetNotFoundError when it is missing or not visible, UploadNotPermittedError
when the caller may not upload to it, or InvalidInputError with a null field and code
TARGET_NOT_ACCEPTING_MEDIA or TARGET_READ_ONLY. Then checks the declared file: InvalidInputError on mimeType
(UNSUPPORTED_FILE_TYPE) or size (FILE_TOO_LARGE). mimeType must be the file's canonical type, and the PUT must
send that same value as Content-Type.
"""
```

- [ ] **Step 1: Write the failing tests**

```java
// ResourceServiceImplRequestUploadTest
@ParameterizedTest @CsvSource({
  "USER_PROFILE_PICTURE, image/jpeg, 5242880",
  "GAME_MEDIA, image/png, 10485760",
  "CHAT_MEDIA, video/mp4, 104857600"})
void sizeAtTheLimit_isAccepted(UploadPurpose purpose, String mime, long size) { /* assert response.url() and verify(repo).save(any()) */ }
@ParameterizedTest @CsvSource({
  "USER_PROFILE_PICTURE, image/jpeg, 5242881",
  "GAME_MEDIA, image/png, 10485761",
  "CHAT_MEDIA, video/mp4, 104857601"})
void oneByteOverTheLimit_isFileTooLarge(UploadPurpose purpose, String mime, long size) { /* field "size" */ }
@Test void videoAsProfilePicture_isUnsupported_notTooLarge() { /* video/mp4, 1 byte → field "mimeType", UNSUPPORTED_FILE_TYPE */ }
@Test void gifAsProfilePicture_isUnsupported() { }
@Test void gifOnGameMedia_isAccepted() { /* image/gif on GAME_MEDIA: assert response.url() and verify(repo).save(any()) */ }
@Test void guardRefusal_winsOverBadFile() { /* NotFound + application/pdf → UploadTargetNotFoundException */ }
@Test void badFile_writesNothing() { /* application/pdf: InvalidInputException; verify(repo, never()).save(any()); verifyNoInteractions(s3) */ }

// RequestUploadIntegrationTest
@Test void pdfAsProfilePicture_returnsUnsupportedFileType() { /* InvalidInputError, field mimeType */ }
@Test void svgOnChat_returnsUnsupportedFileType() { }
@Test void heicOnGame_returnsUnsupportedFileType() { }
@Test void oversizeImageOnGame_returnsFileTooLarge() { /* field size */ }
@Test void strangerWithPdf_privateGame_getsTargetNotFound_notFileError() { }
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.resource.service.impl.ResourceServiceImplRequestUploadTest" --tests "com.wilton.playground.integration.RequestUploadIntegrationTest"`. Expected: the rejection tests fail (`RequestUploadResponse` returned).
- [ ] **Step 3: Implement** the Interfaces above.
- [ ] **Step 4: Run the tests and verify they pass.** Use the Step 2 command, plus `--tests "com.wilton.playground.integration.ResourceConfirmIntegrationTest" --tests "com.wilton.playground.integration.GameMediaUploadIntegrationTest" --tests "com.wilton.playground.integration.ChatMediaUploadIntegrationTest"`. These pass unchanged: the fixtures use `image/png`, size 1024 and `f.bin`, and D12 removes any extension rule. Expected: PASS.
- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/resource/service/impl/ResourceServiceImpl.java src/main/java/com/wilton/playground/common/controller/dto/error/InvalidInputError.java src/main/resources/graphql src/test/java/com/wilton/playground/resource src/test/java/com/wilton/playground/integration/RequestUploadIntegrationTest.java
git commit -m "feat(resource): reject disallowed file types and oversize declarations at requestUpload" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 6: `requestUpload` rate limit

**Seat:** `design` for the union member. The limits are PO-U2-1.

**Files:**
- Create: `J:resource/service/impl/UploadRateLimiter.java`, `J:resource/service/exception/UploadRateLimitException.java`
- Modify: `J:resource/service/impl/ResourceServiceImpl.java`, `J:resource/controller/ResourceController.java`
- Modify: `G:resource.graphqls:177`: add `| RateLimitedError`. Modify `G:schema.graphqls`: append to the `requestUpload` doc: `Limited to 30 requests per minute and 200 per hour (RateLimitedError); refused requests do not count.`
- Test: `T:resource/service/impl/UploadRateLimiterTest.java`, `T:resource/service/impl/ResourceServiceImplRequestUploadTest.java`, `T:resource/controller/ResourceControllerGraphQlTest.java`, `T:integration/RequestUploadIntegrationTest.java`, `T:configuration/graphql/SchemaConventionsTest.java` (the exact-members test), `T:resource/service/impl/ResourceServiceImpl{Confirm,Delete,GameMedia}Test.java` (constructor)

**Interfaces:**
- Produces: `@Component public class UploadRateLimiter` with `void consume(Long userId)`, throwing `UploadRateLimitException`.
  - Buckets keyed by user id in a `ConcurrentHashMap`, each with two greedy bands: 30 per minute, 200 per hour.
  - Public `@Autowired` no-arg constructor using the constants, plus a package-private `UploadRateLimiter(int perMinute, int perHour)` for tests.
  - Uses `bucket.tryConsumeAndReturnRemaining(1)`. On refusal, `retryAfterSeconds = (int) Math.max(1, Math.ceil(probe.getNanosToWaitForRefill() / 1_000_000_000.0))`, the rounding `UserIcalTokenController.java:35` uses.
  - Logs `log.warn("rate_limited userId={} operation=requestUpload", userId)`.
  - Third per-user Bucket4j limiter, a deliberate copy (D13): `resource` may not depend on `core`, and a shared helper in `common` is a separate chore.
- Produces: `UploadRateLimitException(int retryAfterSeconds)` with `getRetryAfterSeconds()` and message `"You are requesting uploads too quickly. Please try again shortly."`.
- Changes `ResourceServiceImpl`: constructor adds `UploadRateLimiter`. `requestUpload` calls `uploadRateLimiter.consume(principal.id())` after `acceptedFormat` and before the save (D9).
- Changes `ResourceController.requestUpload`: `catch (UploadRateLimitException e)` → `new RateLimitedError(e.getMessage(), e.getRetryAfterSeconds())`.

- [ ] **Step 1: Write the failing tests**

```java
// UploadRateLimiterTest
@Test void underTheMinuteLimit_passes() { /* new UploadRateLimiter(3, 100): assertThatCode(() -> { three consume(1L) }).doesNotThrowAnyException() */ }
@Test void overTheMinuteLimit_throwsWithRetryAfterAtLeastOneSecond() { }
@Test void overTheHourLimit_throws() { /* new UploadRateLimiter(100, 3): fourth call throws */ }
@Test void usersHaveIndependentBuckets() { }
@Test void defaultLimits_areThirtyPerMinute() { /* new UploadRateLimiter(): 30 pass, 31st throws */ }

// ResourceServiceImplRequestUploadTest
@Test void rateLimit_runsAfterGuardAndPolicy_beforeWrite() { /* InOrder */ }
@Test void guardRefusal_doesNotConsume() { /* verifyNoInteractions(uploadRateLimiter) */ }
@Test void policyRefusal_doesNotConsume() { }

// ResourceControllerGraphQlTest
@Test void requestUpload_rateLimited_returnsRetryAfter() { /* __typename RateLimitedError, retryAfterSeconds 12 */ }

// RequestUploadIntegrationTest
@Test void repeatedRequestsInAMinute_eventuallyReturnRateLimitedError() {
  /* Up to 40 requests as one user: at least 30 succeed; a RateLimitedError with retryAfterSeconds >= 1
     appears by the 40th. Exactness is pinned by the unit test defaultLimits_areThirtyPerMinute (the greedy
     band refills a token every 2 seconds, so an exact 31st-request assertion would be timing-dependent). */
}
@Test void rejectedRequests_doNotConsumeRateLimit() { /* 31 oversize requests, then one valid → RequestUploadResponse */ }
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.resource.service.impl.UploadRateLimiterTest" --tests "com.wilton.playground.resource.service.impl.ResourceServiceImplRequestUploadTest" --tests "com.wilton.playground.resource.controller.ResourceControllerGraphQlTest" --tests "com.wilton.playground.integration.RequestUploadIntegrationTest"`. Expected: compile failure (`UploadRateLimiter` is not defined).
- [ ] **Step 3: Implement** the Interfaces above. Each test user has a fresh id (sequences are not restarted, `AbstractIntegrationTest:168-172`), so buckets do not leak between tests.
- [ ] **Step 4: Run the tests and verify they pass.** Use the Step 2 command, plus `--tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest"`. Expected: PASS.
- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/resource src/main/resources/graphql src/test/java/com/wilton/playground/resource src/test/java/com/wilton/playground/integration/RequestUploadIntegrationTest.java src/test/java/com/wilton/playground/configuration/graphql/SchemaConventionsTest.java
git commit -m "feat(resource): rate limit requestUpload per user" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 7: Server-generated keys and sanitized display names

**Seat:** none.

**Files:**
- Create: `J:resource/domain/UploadFilenameSanitizer.java`, `T:resource/domain/UploadFilenameSanitizerTest.java`
- Modify: `J:resource/domain/ResourceKeyGenerator.java`, `J:resource/service/impl/ResourceServiceImpl.java`
- Test: `T:resource/service/impl/ResourceServiceImplRequestUploadTest.java`, `T:integration/RequestUploadIntegrationTest.java`, `T:integration/UploadTestFixtures.java` (add `String filename(String resourceId)`)

**Interfaces:**
- Consumes: Task 5's `FileFormat format`.
- Changes: `ResourceKeyGenerator.generateKey(UploadPurpose purpose, Long targetId, FileFormat format)` returns `purpose.keyPrefix() + "/" + targetId + "/" + UUID.randomUUID() + "." + format.extension()`. No user input reaches the key.
- Produces: `public final class UploadFilenameSanitizer` with `static String sanitize(String filename, FileFormat format)`. The order matters:
  1. `Normalizer.normalize(filename, Normalizer.Form.NFC)`
  2. keep what follows the last `/` or `\`
  3. remove every `[\p{C}\p{Zl}\p{Zp}]` code point (control, format, surrogate, private use, unassigned, plus U+2028 and U+2029, which are not in `\p{C}`)
  4. `strip()`
  5. if blank, `.` or `..`, return `"upload." + format.extension()`
  6. cap at 255 code points with `offsetByCodePoints`, so a surrogate pair is never split
- Changes `ResourceServiceImpl.requestUpload`: `setFilename(UploadFilenameSanitizer.sanitize(request.filename(), format))`, `setKey(generateKey(purpose, targetId, format))`, `setMimeType(format.mimeType())`, and `generatePresignedUploadUrl(key, format.mimeType())`. Under D5 the canonical type equals what the client declared, so the PUT signature keeps matching.

- [ ] **Step 1: Write the failing tests**

```java
// UploadFilenameSanitizerTest: one assertion per row, format PNG
// "photo.png"                → "photo.png"
// "../../etc/passwd"         → "passwd"
// "C:\\Users\\me\\photo.png" → "photo.png"
// "a\u0000b.png"             → "ab.png"
// "evil\u202Egnp.exe"        → "evilgnp.exe"
// "\uD800name.png"           → "name.png"
// "e\u0301.png"              → "\u00E9.png"
// "///", "..", "\u0000"      → "upload.png"
@Test void capsAt255CodePoints_withoutSplittingASurrogatePair() { /* "😀".repeat(300) → codePointCount == 255, no lone surrogate */ }

// ResourceServiceImplRequestUploadTest
@Test void key_hasPrefixTargetUuidAndCanonicalExtension_noUserFilename() {
  // filename "evil/../name.jpeg", GAME_MEDIA, target 5, image/jpeg
  // saved key matches ^game/5/[0-9a-f-]{36}\.jpg$
}
@Test void storedMimeAndSignedMime_areCanonical() { /* verify(s3).generatePresignedUploadUrl(key, "image/png") */ }

// RequestUploadIntegrationTest
@Test void filenameWithNulByte_isStoredSanitized_notInternalError() { /* filename variable "a\u0000b.png" → RequestUploadResponse; fixtures.filename == "ab.png" */ }
@Test void key_containsNoUserFilename() { /* fixtures.key has no "secret-name" for filename "secret-name.png" */ }
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.resource.domain.UploadFilenameSanitizerTest" --tests "com.wilton.playground.resource.service.impl.ResourceServiceImplRequestUploadTest" --tests "com.wilton.playground.integration.RequestUploadIntegrationTest"`. Expected: compile failure; after a stub, the NUL test fails with a top-level error.
- [ ] **Step 3: Implement** the Interfaces above.
- [ ] **Step 4: Run the tests and verify they pass.** Use the Step 2 command, plus `--tests "com.wilton.playground.integration.GameMediaUploadIntegrationTest"` (the `game_media.url` unique index takes the key). Expected: PASS.
- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/resource src/test/java/com/wilton/playground/resource src/test/java/com/wilton/playground/integration/RequestUploadIntegrationTest.java src/test/java/com/wilton/playground/integration/UploadTestFixtures.java
git commit -m "feat(resource): generate upload keys server-side and sanitize display names" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 8: Ruling U1-R1: a non-uploader's confirm collapses to not-found

**Seat:** `design` for the doc change only. `CB`/`SEC-B`: the Cerbos `confirm` rule stays; only its denial outcome changes (C2 "authorize before reveal").

**Files:**
- Modify: `J:resource/service/impl/ResourceServiceImpl.java:132-138`: inside `lockPendingUpload`, replace `canUserPerformActionStrict` (see Interfaces).
- Modify: `J:resource/service/ResourceService.java`: remove the `AccessDeniedException` `@throws` from `confirmUpload` and `lockPendingUpload`; the `lockPendingUpload` doc says a non-uploader is the same not-found.
- Modify: `G:schema.graphqls:706`: `An unreadable or missing game returns GameNotFoundError; lacking game_media:create is top-level FORBIDDEN. The game must be IN_PROGRESS, COMPLETE or FINALIZED (GameNotInProgressError). A resourceId not requested for game media, or requested by another user, returns ResourceNotFoundError.`
- Test: `T:resource/service/impl/ResourceServiceImplConfirmTest.java:160-167`, `T:integration/GameMediaUploadIntegrationTest.java:95-110`, `T:integration/ChatMediaUploadIntegrationTest.java`

**Interfaces:**
- Changes `lockPendingUpload`, the last check:

```java
if (!SecurityUtil.canUserPerformAction(permissionService, principal, RESOURCE_NAME, pending,
        PlaygroundResourceAction.CONFIRM, resourceOwnerEnricher(pending))) {
    log.warn("authz_denied principalId={} kind={} id={} action={} outcome={}",
            principal.id(), RESOURCE_NAME, resourceId, PlaygroundResourceAction.CONFIRM, "NOT_FOUND");
    throw new ResourceNotFoundException(RESOURCE_NAME, "id", resourceId);
}
```

- Order is unchanged: wrong context still answers before the uploader check.

- [ ] **Step 1: Write the failing tests**

```java
// ResourceServiceImplConfirmTest: replaces notUploader_throwsAccessDenied
@Test void notUploader_throwsNotFound_identicalToUnknownId() {
  // ResourceNotFoundException; getResourceName()=="resource_metadata"; getFieldValue()==RESOURCE_ID
}

// GameMediaUploadIntegrationTest: replaces nonUploader_confirmsOthersGameUpload_forbidden_noRow_staysRequested
@Test void nonUploader_confirmsOthersGameUpload_returnsResourceNotFoundError_noRow_staysRequested() {
  // fixtures.typename(stranger, ...) == "ResourceNotFoundError"; gameMediaRows zero; status REQUESTED
}

// ChatMediaUploadIntegrationTest
@Test void memberSendsAnotherMembersPendingUpload_returnsResourceNotFoundError() { /* resource stays REQUESTED; no message */ }
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.resource.service.impl.ResourceServiceImplConfirmTest" --tests "com.wilton.playground.integration.GameMediaUploadIntegrationTest" --tests "com.wilton.playground.integration.ChatMediaUploadIntegrationTest"`. Expected: the three new tests fail with `AccessDeniedException` / top-level FORBIDDEN.
- [ ] **Step 3: Implement** the Interfaces above. Remove the `AccessDeniedException` import from the test.
- [ ] **Step 4: Run the tests and verify they pass** (same command). Expected: PASS.
- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/resource src/main/resources/graphql/schema.graphqls src/test/java/com/wilton/playground/resource src/test/java/com/wilton/playground/integration
git commit -m "fix(resource): collapse a non-uploader's confirm to ResourceNotFoundError (ruling U1-R1)" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 9: `deleteResource` is limited to generically confirmed purposes

**Seat:** `design` for the doc change only.

**Files:**
- Modify: `J:resource/service/impl/ResourceServiceImpl.java:179-196`
- Modify: `J:resource/service/ResourceService.java:112-122`
- Modify: `G:schema.graphqls:709-711`: `Delete a resource and its backing file. Only for userProfilePicture uploads; game and chat media are removed through deleteGameMedia and deleteChatMessage, and their ids return ResourceNotFoundError. Only the uploader may delete.`
- Test: `T:resource/service/impl/ResourceServiceImplDeleteTest.java` (set `row.setPurpose(USER_PROFILE_PICTURE)` in `setUp`), `T:integration/GameMediaUploadIntegrationTest.java`, `T:integration/ChatMediaUploadIntegrationTest.java`, `T:integration/ResourceConfirmIntegrationTest.java`

**Interfaces:**
- Changes `deleteResource`: after `findById`, `if (!row.getPurpose().confirmedGenerically()) throw new ResourceNotFoundException(RESOURCE_NAME, "id", resourceId);`, before the Cerbos check. A game or chat id is then indistinguishable from an unknown id (review §3.2).
- Unchanged: `deleteForOwningModule` has no purpose check; `deleteGameMedia` keeps working.

- [ ] **Step 1: Write the failing tests**

```java
// ResourceServiceImplDeleteTest
@ParameterizedTest @EnumSource(value = UploadPurpose.class, names = {"GAME_MEDIA", "CHAT_MEDIA"})
void deleteResource_gameOrChatRow_throwsNotFound_beforeCerbos_keepsRow(UploadPurpose purpose) {
  // verifyNoInteractions(permissionService); verify(repo, never()).delete(any())
}
@Test void deleteForOwningModule_gameRow_stillDeletes() { }

// GameMediaUploadIntegrationTest
@Test void uploaderDeleteResource_onOwnConfirmedGameMedia_returnsResourceNotFoundError_mediaIntact() { /* gameMediaRows 1; resourceRows 1 */ }

// ChatMediaUploadIntegrationTest
@Test void uploaderDeleteResource_onOwnSentChatMedia_returnsResourceNotFoundError_messageKeepsResource() { }

// ResourceConfirmIntegrationTest
@Test void nonUploader_deleteProfilePicture_staysTopLevelForbidden() { /* D6 */ }
```

- [ ] **Step 2: Run the tests and verify they fail.** Run: `./gradlew test --tests "com.wilton.playground.resource.service.impl.ResourceServiceImplDeleteTest" --tests "com.wilton.playground.integration.GameMediaUploadIntegrationTest" --tests "com.wilton.playground.integration.ChatMediaUploadIntegrationTest" --tests "com.wilton.playground.integration.ResourceConfirmIntegrationTest"`. Expected: the game and chat cases fail (`DeleteResourceResponse`; rows gone). `nonUploader_deleteProfilePicture…` passes already and pins D6.
- [ ] **Step 3: Implement** the Interfaces above.
- [ ] **Step 4: Run the tests and verify they pass** (same command). Expected: PASS.
- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/resource src/main/resources/graphql/schema.graphqls src/test/java/com/wilton/playground/resource src/test/java/com/wilton/playground/integration
git commit -m "fix(resource): restrict deleteResource to generically confirmed purposes" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 10: U2 ready gate

- [ ] **Step 1:** `./gradlew clean assemble -x test`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 2:** `./gradlew spotlessApply && git diff --exit-code`. Expected: exit 0.
- [ ] **Step 3:** `./gradlew test`. Expected: all pass, including `ModularityTests`, `SchemaConventionsTest` and every Cerbos-backed suite. Record total and passed.
- [ ] **Step 4: Scope checks.** Each must hold:
  - `git diff main --stat -- cerbos/policies` is empty.
  - `git diff main --stat -- src/main/java/com/wilton/playground/core/package-info.java src/main/java/com/wilton/playground/notification/package-info.java src/main/java/com/wilton/playground/resource/package-info.java` is empty.
  - `git diff main --stat -- src/main/resources/graphql/league src/main/resources/graphql/group` is empty.
  - `grep -rn "ResourceOwnerType\|ResourceStorageType\|InvalidUploadContextError\|storage_type\|getLocal()" src/` has no hits.
  - `grep -rnE "ifNoneMatch|contentLength\(|uploadHeaders|tika|UploadRejectedError|FILE_EXTENSION_MISMATCH" src/main` has no hits.
  - `grep -n "UNIQUE INDEX.*resource_metadata" src/main/resources/db/migration/V1__initial_schema.sql` has no hits (D3). `resource_metadata_key_uq` is a table constraint, so it does not match.
  - `grep -n "resource_metadata_key_idx" src/main/resources/db/migration/V1__initial_schema.sql` has no hits, and `grep -n "game_media_resource_idx\|game_media_user_idx\|resource_metadata_user_idx\|resource_metadata_key_uq\|resource_metadata_status_chk" src/main/resources/db/migration/V1__initial_schema.sql` has one hit per name (O4, H1).
  - `grep -n "getGameMedia\|getResourcesByOwner(" src/main/java/com/wilton/playground/resource/service/ResourceService.java` still hits.
- [ ] **Step 5: Phase 4 greps** (`springboot-verification`). No new hits for `System\.out\.print` or `password\s*=\s*"\|sk-\|api_key`. New `e\.getMessage()` hits only on domain exceptions in `ResourceController`.
- [ ] **Step 6: Phase 5 diff review** (`git diff --stat main...`). Checklist: no debug logs; no key, URL or filename in a log line; every `requestUpload` exception caught in the controller; guards have no `try`/`catch`; no wildcard imports.
- [ ] **Step 7: PR description.** It contains:
  - the VERIFICATION REPORT
  - **Dev DB:** V1 was edited in place. Drop and recreate the dev database before running this branch
  - **Limits:** PO-2/PO-5 are enforced at request time on declared values only. Actual bytes are verified in U3
  - D2, D3 and D6, each in a line
  - PO-U2-1 to PO-U2-4 with the defaults taken
  - **Client:** no break at merge, but profile GIFs and 5-10 MB avatars are newly refused until W-U2 aligns the copy (table in W-U2). W-U2 must follow U2, never precede it, and needs the B8 sync first
  - **Not deleted, flagged for later:** `ResourceService.getGameMedia` has no callers; `ResourceService.getResourcesByOwner` has no callers; a soft-deleted `MediaChatMessage` keeps its PERMANENT resource; `resource_metadata:create` in Cerbos is never checked
  - **Limiter duplication:** `UploadRateLimiter` is a third per-user Bucket4j limiter, a deliberate copy (D13); a shared helper in `common` is a separate chore
  - **Accepted residual (timing):** a missing id returns before the participant, invitee and Cerbos work, so an unknown id may answer measurably faster than an unreadable one. Every other read path has the same property, ids are sequential, and C2 scopes the rule to responses

  Per team rule it does not link `.claudedoc` files. Mark ready only when the report says READY.

---

## W-U2: Client PR

**Goal:** Remove the LOCAL branches, match the PO limits, and show the new request-time errors in specific copy.

**Merge order:**
1. The in-flight B8 client sync PR merges first. It touches no upload code, but `schema.graphqls` is regenerated whole, so a later sync must sit on top of it.
2. Backend U2 merges to `main`; pull `../playground-backend` to `main` locally. Per C10 and the local-only rule, that is the "deployed" gate.
3. W-U2 runs `npm run schema:sync` from that checkout, then merges.

There is no lockstep: the PUT contract is unchanged, so the client keeps working between steps 2 and 3.

**What the backend changes do to the unmodified client:**

| Backend change | Breaks the client? | Evidence | W-U2 action |
|---|---|---|---|
| `InvalidUploadContextError` removed from the union | **No.** The client selects `... on Error { message }` and never names the type | `W:src/app/[locale]/upload/actions.ts:54`; the only other hit is `W:schema.graphqls` | schema sync |
| `uploadUrl` nullable → `String!` | **No at runtime.** Three branches go dead, and the Playwright mock's `uploadUrl: null` no longer matches the schema | `conversation-view.tsx:409-416`, `game-media-gallery.tsx:136-142`, `profile-avatar.tsx:104-113`, `tests/fixtures/mock-data/chat.ts:184`, `actions.ts:12` | Task W1 |
| Context inputs renamed `…Input` | **No.** `__args` are inlined; no type name is sent | `actions.ts:48-49` | schema sync |
| New union members | **No.** They reach the user as a server-worded toast | `errorFragment` is `... on Error` | Task W3 |
| Profile GIF and 5–10 MB profile images refused | **Behaviour gap, not a crash.** Client validation passes, a toast appears, and the copy still promises GIF and 10 MB | `upload-validation.ts:41-45,60-68`, `messages/en.json:153-154` | Task W2 |
| `RateLimitedError` on `requestUpload` | **Behaviour gap.** `retryAfterSeconds` is not selected; multi-file gallery uploads hit it per file | `game-media-gallery.tsx:209-212` | Task W3 |
| Non-uploader confirm collapses; `deleteResource` purpose limit | **No.** `deleteResource` is only called from `profile-avatar.tsx:126,152` | grep | none |
| Key format; sanitized `filename` | **No.** `Resource.filename` is display only | code | none |

### Task W1: Sync the schema; `uploadUrl` is always a string

**Files:**
- Modify: `W:schema.graphqls` (generated, `npm run schema:sync`)
- Modify: `W:src/app/[locale]/upload/actions.ts:10-16,67-72`
- Modify: `W:src/components/chat/conversation-view.tsx:404-416`, `W:src/components/game/game-media-gallery.tsx:125-142`, `W:src/components/profile/profile-avatar.tsx:99-113`: drop the null guards and comments; always PUT
- Modify: `W:tests/fixtures/mock-data/chat.ts:184`: `uploadUrl: "/test-s3-put",`
- Modify: `W:tests/pages/chat.spec.ts` (before the `goto` at `:184`): `let putCalled = false; await authenticatedPage.route("**/test-s3-put", (route) => { putCalled = true; return route.fulfill({ status: 200 }); });`, and `expect(putCalled).toBe(true)` after the send. The browser's PUT is outside MSW. A same-origin URL avoids engine-specific CORS preflight behaviour under `route.fulfill`.
- Test: `W:__tests__/[locale]/upload/actions.test.ts`

**Interfaces:**
- Produces, in `actions.ts`:

```ts
export type RequestUploadResult =
  | { success: true; uploadUrl: string; resourceId: string }
  | { success: false; errorType: string; message: string };
```

  Call sites narrow on `success`, so the `|| !result.resourceId` checks go.

- [ ] **Step 1: Baseline.** W1 is a removal with no new behaviour, so there is no failing test (`!r.success || !r.resourceId` narrows the new union fine, and `if (r.uploadUrl)` is legal on `string`). Run `npx tsc --noEmit 2>&1 | tee /tmp/w1-tsc-base.txt` and the Step 4 Playwright command on the unchanged client to record the baseline.
- [ ] **Step 2: Run:** `npm test -- --run __tests__/components/game __tests__/\[locale\]/upload 2>&1 | tee /tmp/w1.txt`. Expected: PASS before and after (existing tests only).
- [ ] **Step 3: Implement** the Files list. The `route("**/test-s3-put")` handler asserts it was called: `let putCalled = false; …route.fulfill…; expect(putCalled).toBe(true)`, so the Playwright run pins that the client always PUTs.
- [ ] **Step 4: Run** the Step 2 commands, plus `npx tsc --noEmit 2>&1 | tee /tmp/w1-tsc.txt` and `npx playwright test --project=chromium tests/pages/chat.spec.ts 2>&1 | tee /tmp/w1-pw.txt`. Expected: PASS, including "a captioned media message can be sent".
- [ ] **Step 5: Commit** with subject `chore(schema): sync schema.graphqls after U2; uploadUrl is always present`.

### Task W2: Align client limits with the product decision (moved from W-U3, D1)

**Files:**
- Modify: `W:src/lib/upload-validation.ts`
- Modify: `W:messages/en.json:153-154`: `"fileTooLarge": "Image must be less than 5 MB"`, `"invalidType": "Please select a JPEG, PNG, or WebP image"`
- Test: `W:__tests__/lib/upload-validation.test.ts`

**Interfaces:**
- Produces: `PROFILE_PICTURE_MIME_TYPES = ["image/jpeg", "image/png", "image/webp"] as const`, `MAX_PROFILE_PICTURE_SIZE = 5 * 1024 * 1024`.
- Changes: `getAcceptAttribute("profilePicture")` and `validateFile(file, "profilePicture")` use those two. `IMAGE_MIME_TYPES` keeps GIF for game and chat. `getMaxSizeLabel` is unchanged; only game and chat call it.

- [ ] **Step 1: Write the failing tests**

```ts
it("rejects GIF for profilePicture", () => { /* invalidType */ });
it("accepts GIF for gameMedia and chatMedia", () => {});
it("accepts a profile picture of exactly 5 MB", () => {});
it("rejects a profile picture over 5 MB", () => { /* MAX_PROFILE_PICTURE_SIZE + 1 → fileTooLarge */ });
it("omits GIF from the profilePicture accept attribute", () => {});
```

- [ ] **Step 2: Run:** `npm test -- --run __tests__/lib/upload-validation.test.ts 2>&1 | tee /tmp/w2.txt`. Expected: the new tests FAIL.
- [ ] **Step 3: Implement** the Files list.
- [ ] **Step 4: Run** the Step 2 command. Expected: PASS.
- [ ] **Step 5: Commit** with subject `fix(upload): match profile picture formats and size to the server policy`.

### Task W3: Show request-time errors in specific copy

Load `web-design-guidelines` for the copy, and `json-to-graphql-query-guidelines` for the selection.

**Files:**
- Create: `W:src/lib/upload-errors.ts`, `W:__tests__/lib/upload-errors.test.ts`
- Modify: `W:src/app/[locale]/upload/actions.ts`: `requestUpload`'s `__on` adds `invalidInputErrorFragment`, `authorizationErrorFragment` and `{ __typeName: "RateLimitedError", retryAfterSeconds: true }`. Both fragments may only be spread into unions containing those members (`W:src/lib/graphql-fragments.ts:561-574`); `RequestUploadResult` now does.
- Modify: `W:src/components/profile/profile-avatar.tsx:99-101`, `W:src/components/game/game-media-gallery.tsx:125-133`, `W:src/components/chat/conversation-view.tsx:404-406`
- Modify: `W:messages/en.json`
- Test: `W:__tests__/[locale]/upload/actions.test.ts:85-120` and the matching game and chat cases (the failure shape gains fields), `W:__tests__/components/game/game-media-gallery.test.tsx`

**Interfaces:**
- Changes the failure branch of `RequestUploadResult`: `{ success: false; errorType: string; message: string; code: string | null; isAuthorizationError: boolean; retryAfterSeconds: number | null }`. The `GRAPHQL_ERROR` and `UNEXPECTED_ERROR` branches return `code: null, isAuthorizationError: false, retryAfterSeconds: null`.
- Produces, in `upload-errors.ts`:

```ts
export type UploadFailureReason =
  | "invalidType" | "fileTooLarge" | "uploadRateLimited"
  | "notPermitted" | "targetUnavailable" | "targetNotFound";

export function uploadFailureReason(failure: {
  errorType: string; code: string | null; isAuthorizationError: boolean;
}): UploadFailureReason | null;
```

| Input | Reason |
|---|---|
| `code === "UNSUPPORTED_FILE_TYPE"` | `invalidType` |
| `code === "FILE_TOO_LARGE"` | `fileTooLarge` |
| `code === "TARGET_NOT_ACCEPTING_MEDIA"` or `"TARGET_READ_ONLY"` | `targetUnavailable` |
| `errorType === "RateLimitedError"` | `uploadRateLimited` |
| `isAuthorizationError` | `notPermitted` |
| `errorType === "UploadTargetNotFoundError"` | `targetNotFound` |
| anything else | `null` (fall back to `message`, then the existing generic string) |

- Each call site: `const reason = uploadFailureReason(result); toast.add({ title: reason ? t(`errors.${reason}`, { limit: getMaxSizeLabel(file.type), seconds: result.retryAfterSeconds ?? 60 }) : result.message || <existing fallback>, type: "error" })`. The `60` mirrors `add-link-dialog.tsx:125`. In `conversation-view.tsx` the prefix is `media.errors.`. Game and chat call `getMaxSizeLabel(file.type)`. The profile avatar's file is `selectedFile`, and `profile.picture.errors` has no `{limit}`, so it passes no `limit`; it uses `invalidType`, `fileTooLarge` and `uploadRateLimited` only.
- Do not touch `game.media.errors.rateLimited`; `add-link-dialog.tsx:127,154` owns it ("Too many links added recently…").
- New copy:

| Key | `game.media.errors` | `chat.media.errors` | `profile.picture.errors` |
|---|---|---|---|
| `uploadRateLimited` | Too many uploads. Try again in {seconds}s. | same | same |
| `notPermitted` | You can't add media to this game. | You can't send files here. | n/a |
| `targetUnavailable` | Media can't be added to this game right now. | This conversation is read-only. | n/a |
| `targetNotFound` | This game is no longer available. | This conversation is no longer available. | n/a |

- [ ] **Step 1: Write the failing tests**

```ts
// upload-errors.test.ts: one case per table row, including unknown → null

// actions.test.ts
it("selects field, code and retryAfterSeconds on requestUpload", () => { /* validateOperation("mutation", callArg) from __tests__/helpers/schema-contract.ts validates the spreads against the committed schema, as the settings, chat and game action tests do; it also fails on a W-U2 built on an unsynced schema */ });
it("returns code for InvalidInputError", async () => { /* mock { __typename, message, field: "size", code: "FILE_TOO_LARGE" } */ });
it("returns retryAfterSeconds for RateLimitedError", async () => {});
it("flags UploadNotPermittedError as an authorization error", async () => { /* authorizationErrorType set */ });

// game-media-gallery.test.tsx
it("shows the size copy when the server returns FILE_TOO_LARGE", async () => {});
it("shows the countdown copy when rate limited", async () => {});
```

- [ ] **Step 2: Run:** `npm test -- --run __tests__/lib/upload-errors.test.ts __tests__/\[locale\]/upload __tests__/components/game 2>&1 | tee /tmp/w3.txt`. Expected: FAIL (module not found; selection missing).
- [ ] **Step 3: Implement** the Interfaces above. `extractMutationResult` already returns `field`, `code` and `isAuthorizationError`; read `retryAfterSeconds` from the raw union the same way `W:src/app/[locale]/game/media-actions.ts:98` does.
- [ ] **Step 4: Run** the Step 2 command. Expected: PASS.
- [ ] **Step 5: Commit** with subject `feat(upload): show specific copy for request-time upload errors`.

### Task W4: W-U2 ready gate

- [ ] **Step 1:** `npm run lint`, `npm run build`, `npm test 2>&1 | tee /tmp/wu2-unit.txt`. Expected: all pass.
- [ ] **Step 2:** `npx playwright test 2>&1 | tee /tmp/wu2-pw.txt` (bare, all three browsers, once before ready). Expected: all pass.
- [ ] **Step 3:** `grep -rn "LOCAL storage\|uploadUrl: null\|uploadUrl?:" src tests __tests__` has no hits. `git diff main --stat -- schema.graphqls` shows only the U2 changes on top of B8.
- [ ] **Step 4: PR description:** states the backend U2 dependency and that `schema.graphqls` was generated from backend `main`; lists the W2 limit changes; no `.claudedoc` links; ends with the Claude Code line.

---

## Later PRs (corrections to `plan-U1.md` and review §5)

- **U3:**
  - write-once presign and `uploadHeaders`, with the signed-headers test first
  - `FileFormat` aliases and normalization (D5)
  - Tika sniffing against the U2 `UploadPurpose` table; HEAD size against `maxBytes`
  - `UploadRejectedError`
  - SINGLE replace **plus** the partial unique index (D3); delete `secondPermanentProfilePicture_sameOwner_isAllowedUntilU3`
  - response content-type/disposition; converter by `FileFormat.category`
- **W-U3:** as review §5, minus the limit alignment, which W2 did.
- **U4:**
  - logo arms and guards; remove the `isLogo` startup exemption
  - add `UploadTargetNotFoundError` to `ConfirmUploadResult`, and `UploadNotPermittedError` to `ConfirmUploadResult` and `DeleteResourceResult`, with a guard check on delete (D6)
  - `TARGET_ARCHIVED`; `logoResourceId` removal
- **Later:** EXIF stripping; bucket CORS/policy; the graphql-best-practice skill update. Delete the flagged dead code in a separate chore.

## Self-review notes

- **Spec coverage** (brief and review §5 U2):
  - `UploadPurpose`/`FileFormat` → Task 1
  - `purpose` column, CHECK, V1 in place, dev-DB note → Tasks 2, 10
  - `owner_type`/`storage_type` decision → D2; partial index decision → D3
  - SPI in `resource.service`, three guards, startup check → Task 3
  - `InvalidInputError` codes → Tasks 4, 5; `UploadTargetNotFoundError`, `UploadNotPermittedError` → Task 4; `RateLimitedError` → Task 6
  - rate limit → Task 6
  - keys without filename, sanitized names → Task 7
  - `…Input` renames, `InvalidUploadContextError` removal → Task 4
  - purpose-restricted `deleteResource` → Task 9
  - LOCAL removal, `uploadUrl: String!` → Task 2
  - ruling U1-R1 → Task 8
  - dead `getGameMedia`, soft-deleted chat media in the PR list → Task 10
  - conflict → D1
- **Review §5 U2 tests:** non-member chat → T4; SCHEDULED participant → T4; PDF profile picture → T5; oversize → T5; rate limit → T6; key has no filename → T7; table → T1; sanitizer → T7; startup check → T3; `ModularityTests` → T1–T4, T10.
- **Review Focus:** each of the five lines has a named test in Tasks 2, 5, 6 or 7.
- **Type consistency:** defined once and reused by name:
  - `UploadPurpose.{keyPrefix, allows, maxBytes, confirmedGenerically, isLogo}`
  - `FileFormat.{mimeType, extension, category, fromMime}`
  - `UploadTargetGuard.{purposes, check}`
  - `UploadTargetDecision.{Allowed, NotFound, Denied, Unavailable}`
  - `UploadTargetGuards.forPurpose`
  - `GameMediaCreateCheck.allows`
  - `RequestUploadRequest(purpose, targetId, filename, mimeType, size)`
  - `lockPendingUpload(Long, UploadPurpose, Long, PlaygroundPrincipal)`
  - `UploadTargetNotFoundException.getTargetId`, `UploadRateLimitException.getRetryAfterSeconds`
  - `UploadRateLimiter.consume`
  - `UploadFilenameSanitizer.sanitize`
  - `ResourceKeyGenerator.generateKey(UploadPurpose, Long, FileFormat)`
  - `UploadTestFixtures.{purpose, seedPendingUpload, filename}`
- **Commit greenness:** Task 1 adds unused code. Task 2 is the only V1 edit and keeps behaviour. Task 3 adds unused beans, and the startup check passes because all three guards land together. Task 4 changes behaviour and migrates its fallout in the same commit. Tasks 5–9 are additive to it.
- **Proportion:** bodies appear only where order decides behaviour (the guard switch, the sanitizer steps, the U1-R1 check). The V1 block is exact because the `database-reviewer` seat reviews it.
