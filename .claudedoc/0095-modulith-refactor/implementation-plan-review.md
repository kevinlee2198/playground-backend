# Implementation Plan Review

Reviewed against actual codebase on 2026-04-04. Every claim was verified by searching source code.

---

## Step 1: Move PlaygroundPrincipal and security dependencies

### 1.1 Move PlaygroundPrincipal

**VERIFIED.** `PlaygroundPrincipal.java` exists at `src/main/java/com/wilton/playground/user/PlaygroundPrincipal.java` (a record with fields: `id`, `username`, `email`, `firstName`, `lastName`, `displayName`, `authorities`, `locale`). Moving to `common/security/` is correct.

**INCORRECT** on import count: The plan says "~130 import statements." The actual count is **119 files** (not ~130). This is minor and won't cause problems, but the agent should update all 119.

### 1.2 Move PlaygroundPrincipalJwtAuthenticationConverter

**VERIFIED.** `PlaygroundPrincipalJwtAuthenticationConverter.java` exists at `src/main/java/com/wilton/playground/common/security/PlaygroundPrincipalJwtAuthenticationConverter.java`. It imports `PlaygroundPrincipal`, `PlaygroundUser`, `PlaygroundUserService` from `user/` -- moving to `configuration/security/` is correct.

**MISSING:** The class is `@Component`-annotated. After moving to `configuration/security/`, confirm that Spring component scanning still picks it up. Since `PlaygroundApplication` sits at `com.wilton.playground` root, scanning covers all sub-packages, so this should be fine. However, `SecurityUtil.java` (in `common/security/`) imports `PlaygroundPrincipalJwtAuthenticationConverter` directly:
- Line 3: `import static com.wilton.playground.common.security.PlaygroundPrincipalJwtAuthenticationConverter.ROLE_PREFIX;`
- Line 66-67: `extractAuthenticationResult()` takes `PlaygroundPrincipalJwtAuthenticationConverter converter` as a parameter.

Moving the converter to `configuration/` would create a `common -> configuration` dependency for `SecurityUtil`. The plan does not address this. Either:
1. Move the `ROLE_PREFIX` constant to `SecurityUtil` or a standalone constants class in `common/security/`.
2. Change `extractAuthenticationResult()` and `extractPrincipalFromToken()` to take a generic `Converter<Jwt, AbstractAuthenticationToken>` parameter instead of the concrete type.

### 1.3 Extract BlockedUserContext interface

**INCORRECT** on what it is. `BlockedUserContext` is at `src/main/java/com/wilton/playground/user/service/BlockedUserContext.java` -- a **concrete class** (not an interface), not annotated as a Spring bean. It has:
- Constructor: `BlockedUserContext(String principalId, UserBlockRepository userBlockRepository)`
- Private no-arg constructor for the `EMPTY` singleton
- Static methods: `empty()`, `orEmpty(BlockedUserContext)`
- Instance methods: `getBlockedUserIds()`, `isBlocked(String userId)`
- Private method: `loadBlockedUserIds()` -- uses `UserBlockRepository`, `UserBlock` (both in `user/`)

**INCORRECT** on clean interface extraction. The plan says "Create an interface in `common/security/BlockedUserContext.java` with the methods that `SecurityUtil` and other `common/` classes call." However, `SecurityUtil` only calls `orEmpty()` (static) and `getBlockedUserIds()` on it (lines 297-298). The problem is:
- The class uses `UserBlockRepository` and `UserBlock` from `user/` in its implementation. An interface split is feasible for the *consumption* side.
- However, many files outside `common/` (81 files total!) use `BlockedUserContext` directly -- as a `@ContextValue` parameter in controllers across ALL modules, as a parameter in service interfaces, etc. These all take the concrete class.
- Splitting into interface + impl means every consumer needs to use the interface type, and the `empty()` / `orEmpty()` static factory methods must also live on the interface or a companion class.
- This is **workable** but significantly more involved than the plan suggests. The interface would need: `getBlockedUserIds()`, `isBlocked(String)`, and the static `empty()` / `orEmpty()` methods would need to be on the interface (since they return `BlockedUserContext`).

---

## Step 2: Configure module declarations and diagnostic test

### 2.1 Change common to CLOSED

**VERIFIED.** `src/main/java/com/wilton/playground/common/package-info.java` exists with `@ApplicationModule(type = ApplicationModule.Type.OPEN)`.

### 2.2 Add @NamedInterface to common sub-packages

**VERIFIED** that no `package-info.java` files exist in any `common/` sub-packages (only the root `common/package-info.java`). All listed packages need new `package-info.java` files.

### 2.3 Root-level package-info.java for feature modules

**VERIFIED** that none of the feature modules have root-level `package-info.java`. The existing `package-info.java` files are all in sub-packages (19 files, all `@NamedInterface` on sub-packages of feature modules).

### 2.4 @Modulithic on PlaygroundApplication

**VERIFIED.** `PlaygroundApplication.java` exists at `src/main/java/com/wilton/playground/PlaygroundApplication.java`. It does NOT have `@Modulithic` -- only `@SpringBootApplication`. The plan is correct.

### 2.5-2.6 ModularityTests

**VERIFIED.** No such test file exists. Instructions are correct.

---

## Step 3: Move enums to correct locations

### Enum count in common/core/

**VERIFIED.** There are exactly **12** files in `common/core/`:
1. `GameInvitationStatus.java`
2. `ParticipationType.java`
3. `GameVisibility.java`
4. `GameRole.java`
5. `SportType.java`
6. `MediaSource.java`
7. `UrlResolutionErrorCode.java`
8. `MediaType.java`
9. `LivestreamSource.java`
10. `GameStatus.java`
11. `GameLifecycleEvent.java`
12. `StatEntryMode.java`

### 3.2 Single-owner enums to core/domain/

**INCORRECT** on `GameVisibility`. The plan lists `GameVisibility` as a "single-owner" enum to move to `core/domain/`. However, `GameVisibility` is imported by `common/security/ResourceAttributeEnrichers.java` (lines 4, 75, 86, 122, 130, 148, 155, 188). Moving it to `core/domain/` would create a `common -> core` dependency, the exact problem the refactoring is trying to avoid.

`GameVisibility` must stay in `common/shared/` (alongside `GameRole`, `GameStatus`, `SportType`).

**VERIFIED** for the remaining 7: `StatEntryMode`, `ParticipationType`, `MediaSource`, `MediaType`, `LivestreamSource`, `UrlResolutionErrorCode`, `GameInvitationStatus` are all truly only imported by `core/` (and `configuration/` for `MediaType` in `GraphQLConfig.java`, but `configuration` is excluded from `verify()`).

### 3.3 GameLifecycleEvent

**VERIFIED.** `GameLifecycleEvent` is imported only by `src/main/java/com/wilton/playground/core/service/impl/GameLifecycleServiceImpl.java`. Moving to `core/domain/` is correct.

### 3.4 Three enums stay in common/shared/

**INCORRECT** -- should be **four** enums staying, not three:
- `SportType` -- used by `core`, `statistic`, `user` (VERIFIED)
- `GameStatus` -- used by `core`, `common/exception/InvalidGameStatusTransitionException` (VERIFIED)
- `GameRole` -- used by `core`, `common/security/ResourceAttributeEnrichers` (VERIFIED)
- **`GameVisibility`** -- used by `core`, `common/security/ResourceAttributeEnrichers` (MISSING from the "stay" list)

### 3.5 NotificationTemplate and ChatRoomRole

**INCORRECT** on `ChatRoomRole` being "used only by notification". `ChatRoomRole` is imported by `common/security/ResourceAttributeEnrichers.java` (line 5, used in `chatRoomMemberList()` method at line 283). Moving it to `notification/domain/` would create a `common -> notification` dependency.

`ChatRoomRole` must either:
1. Stay in `common/` (renamed to `common/shared/`), or
2. The `chatRoomMemberList()` method in `ResourceAttributeEnrichers` must be refactored to accept role strings/generics instead of the enum directly.

**VERIFIED** that `NotificationTemplate` is used by:
- `notification/` (3 files): `NotificationPublisherImplTest`, `NotificationEventListenerTest`, `Notification.java`, `CreateNotificationRequest.java`, `NotificationServiceImplTest`
- `core/` (2 files): `GameInvitationServiceImpl.java`, `GameNotificationListener.java`
- `user/` (4 files): `FollowRequestServiceTest`, `FollowServiceImplTest`, `FollowServiceImpl.java`, `FollowRequestService.java`

So `NotificationTemplate` is a genuinely cross-module enum (used by `notification`, `core`, and `user`). Moving it to `notification/domain/` with `@NamedInterface` exposure works, but the plan should note that `user` also depends on it (not just `core`). This means `user` would need `notification` in its `allowedDependencies` (which it already needs for other reasons -- see Step 10 findings).

---

## Step 4: Move error records to owning modules

### Error record count

**VERIFIED.** There are exactly **40** files in `common/controller/dto/error/`. The breakdown matches the plan (4 + 15 + 7 + 10 + 2 = 38). Wait -- 4 + 15 + 7 + 10 + 2 = 38, not 40.

**INCORRECT** on count in Step 4.2. The header says "15 records" but the bullet list contains **17** names: `InvalidSportConfigError`, `InvalidDateRangeError`, `InvalidGameStatusTransitionError`, `PlayerNotFoundError`, `ParticipantNotFoundError`, `TeamInstanceNotFoundError`, `InvalidParticipantTypeError`, `GameMediaNotFoundError`, `GameNotInProgressError`, `DuplicateMediaError`, `UrlResolutionError`, `RateLimitedError`, `AlreadyInvitedError`, `AlreadyParticipantError`, `InvitationNotFoundError`, `InvalidInvitationStatusError`, `GameCompleteError`. That is 17, not 15.

Updated math: 4 + 17 + 7 + 10 + 2 = 40. The actual list is correct (17 for core), but the header number "15" is wrong.

### 4.6 ResultUnionTypeResolverConfiguration

**VERIFIED.** The plan correctly notes that this resolves by `getSimpleName()`, so package moves are transparent.

---

## Step 5: Move domain exceptions to owning modules

**VERIFIED.** All 8 exception files exist in `common/exception/`:
- `AlreadyInvitedException.java` -- used by `core/` only
- `AlreadyParticipantException.java` -- used by `core/` only
- `GameCompleteException.java` -- used by `core/` only
- `InvalidGameStatusTransitionException.java` -- used by `core/` only
- `InvalidInvitationStatusException.java` -- used by `core/` only
- `UserBlockedException.java` -- needs verification of actual users
- `ResourceNotFoundException.java` -- stays (generic)
- `UnauthenticatedException.java` -- stays (generic)

**MISSING:** `UserBlockedException` is imported by `core/service/impl/GameInvitationServiceImpl.java` (line 14). The plan says move to `user/exception/`, but `core` imports it. This would create a `core -> user/exception/` dependency. Since `core` already depends on `user`, this technically works, but the plan should note that `core/` is the primary consumer and this exception is about user-blocking logic used across modules. It may be better to keep it in `common/exception/` or move it to `core/exception/` instead.

---

## Step 6: Break core <-> user cycle

### 6.1 PlaygroundUser.player field

**VERIFIED.** `PlaygroundUser.java` at line 40-41:
```java
@OneToOne(mappedBy = "playgroundUser")
private Player player;
```
Getter at line 104, setter at line 108. The plan's description is accurate.

### 6.2 UserController resolves User.player

**INCORRECT** on method type and signature. The plan says: "the `@SchemaMapping` method that resolves `player` on `User`." The actual code uses `@BatchMapping`, not `@SchemaMapping`. Specifically in `UserController.java`:

- Line 221-225: `@BatchMapping(typeName = "User", field = "player")` returning `Map<UserGraphQLDto, PlayerGraphQLDto> player(List<UserGraphQLDto> users, ...)`
- Line 227-229: `@BatchMapping(typeName = "CurrentUser", field = "player")` returning `Map<UserGraphQLDto, PlayerGraphQLDto> playerForCurrentUser(List<UserGraphQLDto> users, ...)`
- Line 233-258: Private helper `getPlayer(List<UserGraphQLDto> users, PlaygroundPrincipal principal)` that calls `playerService.getPlayersForUsers(userIds, ...)` and uses `player.getPlaygroundUser().getId()`.

The plan must:
1. Remove **both** `@BatchMapping` methods (not just one).
2. Remove the shared `getPlayer()` private method.
3. Also remove the `@BatchMapping(typeName = "Player", field = "user")` method at line 170-218, which resolves `Player.user` -- this one goes the OTHER direction (it resolves `User` on `Player`) and imports `PlayerGraphQLDto` from `core/`. After removing the `player` batch mappings, the `playerUser` batch mapping at line 170 still imports `PlayerGraphQLDto` from `core/`, keeping the `user -> core` dependency alive.

**INCORRECT** on the proposed replacement. The plan proposes a simple `@SchemaMapping`:
```java
@SchemaMapping(typeName = "User")
public PlayerGraphQLDto player(UserGraphQLDto user) { ... }
```
This changes the resolution from **batched** (N+1 safe) to **unbatched** (N+1 problem). The existing code uses `@BatchMapping` for good reason -- it loads all players in one query per batch. The replacement should also use `@BatchMapping`:
```java
@BatchMapping(typeName = "User", field = "player")
public Map<UserGraphQLDto, PlayerGraphQLDto> player(List<UserGraphQLDto> users, ...) { ... }
```
Plus a second one for `CurrentUser.player`.

**MISSING:** The plan does not mention the `@BatchMapping(typeName = "Player", field = "user")` at line 170 in `UserController`. This method resolves `Player.user`, going from `core`'s `PlayerGraphQLDto` back to `user`'s `UserGraphQLDto`. This is a `user -> core` import (for `PlayerGraphQLDto`). This `@BatchMapping` should **stay** in `UserController` since it resolves the `user` field ON `Player` -- that's the natural direction (`user` module knows how to resolve users). But `PlayerGraphQLDto` must still be importable from `core/controller/dto/` (requires `@NamedInterface`).

### 6.3 Core's PlayerController

**VERIFIED.** `PlayerController.java` exists at `src/main/java/com/wilton/playground/core/controller/PlayerController.java`. It currently has `@QueryMapping player(...)` and `@MutationMapping updatePlayer(...)`. The new `@BatchMapping` for `User.player` and `CurrentUser.player` can be added here. `PlayerController` already depends on `PlayerService`.

### 6.4 Verify no user -> core imports

**INCORRECT.** After removing the `User.player` resolver methods, `UserController` will no longer import from `core/`. But the `PlayerGraphQLDto` import for the `Player.user` batch mapping at line 170 will remain:
```java
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
```

If the goal is truly zero `user -> core` imports, the `Player.user` batch mapping must ALSO move -- but this one logically belongs in `user/` (it resolves the `user` field). This is a `core -> user` direction at the GraphQL schema level but a `user -> core` dependency at the Java import level (because it takes `PlayerGraphQLDto` as input).

Options:
1. Accept this as an allowed `user -> core` dependency and update `allowedDependencies` accordingly.
2. Move this batch mapping to `core/` too (awkward -- `core` would need to import `UserGraphQLDto` and `PlaygroundUserService`).
3. Keep it in `user/` and allow `user -> core` for the DTO import only.

The plan must address this.

---

## Step 7: Extract resource module from common/file/

### 7.1 Files in common/file/

**VERIFIED.** Full file list in `src/main/java/com/wilton/playground/common/file/`:

**controller/**
- `ResourceController.java`

**controller/converter/**
- `ResourceMetadataToResourceGraphQLDto.java`

**controller/dto/** (13 files)
- `ChatMediaUploadContextGraphQLDto.java`
- `ConfirmUploadInputGraphQLDto.java`
- `ConfirmUploadResponseGraphQLDto.java`
- `DeleteResourceInputGraphQLDto.java`
- `DeleteResourceResponseGraphQLDto.java`
- `FileResourceGraphQLDto.java`
- `GameMediaUploadContextGraphQLDto.java`
- `ImageResourceGraphQLDto.java`
- `RequestUploadInputGraphQLDto.java`
- `RequestUploadResponseGraphQLDto.java`
- `ResourceGraphQLDto.java`
- `UploadContextInputGraphQLDto.java`
- `UserProfilePictureUploadContextGraphQLDto.java`

**domain/** (4 files)
- `ResourceKeyGenerator.java`
- `ResourceMetadata.java`
- `ResourceOwnerType.java`
- `ResourceStatus.java`
- `ResourceStorageType.java`

**repository/**
- `ResourceMetadataRepository.java`

**service/**
- `ResourceService.java`
- `S3StorageClient.java`

**service/dto/**
- `PresignedUrlResponse.java`
- `RequestUploadRequest.java`

**service/impl/**
- `ResourceServiceImpl.java`

**job/**
- `StaleResourceCleanupJob.java`

Total: 27 files. The plan lists sub-packages correctly.

**Test files:**
- `src/test/java/com/wilton/playground/common/file/controller/ResourceControllerGraphQlTest.java`
- `src/test/java/com/wilton/playground/common/file/service/impl/ResourceServiceImplGameMediaTest.java`

### 7.3 ResourceController cross-module imports

**INCORRECT** on `resource` module's `allowedDependencies`. The plan (Step 10) says `resource` needs `{"common", "user"}`. But `ResourceController` currently imports:
- `com.wilton.playground.core.controller.dto.ConfirmGameMediaUploadResponseGraphQLDto` (line 21)
- `com.wilton.playground.core.controller.dto.GameMediaGraphQLDto` (line 22)
- `com.wilton.playground.core.domain.GameMedia` (line 23)
- `com.wilton.playground.core.service.GameMediaService` (line 24)
- `com.wilton.playground.notification.controller.dto.MediaChatMessageGraphQLDto` (line 25)

The plan addresses removing the `core` dependency (Step 7.4 -- removing the game media branch). But the plan does NOT address the `notification` dependency: `ResourceController` has a `@BatchMapping(typeName = "MediaChatMessage", field = "resource")` at line 160 that resolves `resource` for `MediaChatMessageGraphQLDto`. This creates a `resource -> notification` dependency.

Options:
1. Move the `MediaChatMessage.resource` batch mapping to `notification/` module.
2. Add `notification` to `resource`'s `allowedDependencies`.
3. Create an interface/DTO in `common/` that `MediaChatMessageGraphQLDto` implements, and have the batch mapping use that.

### 7.4 ConfirmGameMediaUploadResponse

**VERIFIED.** `ConfirmGameMediaUploadResponse` type already exists in `game-media.graphqls` at line 373-375:
```graphql
type ConfirmGameMediaUploadResponse {
  gameMedia: GameMedia!
}
```

**VERIFIED** that `ConfirmUploadResult` union in `resource.graphqls` at line 178 currently includes `ConfirmGameMediaUploadResponse`:
```graphql
union ConfirmUploadResult = ConfirmUploadResponse | ConfirmGameMediaUploadResponse | ResourceNotFoundError
```

The plan to simplify this union and add a separate `confirmGameMediaUpload` mutation is correct.

### 7.5 ResourceControllerGraphQlTest

**VERIFIED** -- the test file has no game media confirm test to remove. The `confirmUpload` tests (lines 132-216) only test the generic upload flow returning `ConfirmUploadResponse` and `ResourceNotFoundError`. There is no test that exercises the `ConfirmGameMediaUploadResponse` path. However, there IS a separate test file: `ResourceServiceImplGameMediaTest.java` which tests the game media flow at the service level -- the plan should mention updating or moving this test.

**MISSING:** `ResourceControllerGraphQlTest` currently lists `@GraphQlTest({ResourceController.class, GameController.class})` and mocks `GameMediaService`, `GameService`, `GameLifecycleService`, etc. After the refactoring, these `core`-related mocks should be removed from this test class.

---

## Step 8: @NamedInterface stripping

The plan lists 10 packages to remove `@NamedInterface` from. Here is the cross-module import analysis for each:

### 8.3 Packages marked for @NamedInterface REMOVAL

1. **`core/controller/converter/`** -- `configuration/WebConfiguration.java` imports from it. **WILL BREAK if removed** (unless `configuration` is filtered from `verify()`). Since `configuration` IS filtered from `verify()`, this is actually safe to remove.

2. **`core/controller/factory/`** -- imported by **12 non-core files** (`statistic` controllers, `notification/controller/NotificationController.java`). **WILL BREAK.** `@NamedInterface` MUST be kept on `core/controller/factory/`.

3. **`core/repository/`** -- imported by **12 non-core files** (`statistic` service impls, `common/file/service/impl/ResourceServiceImpl.java`). **WILL BREAK.** `@NamedInterface` MUST be kept on `core/repository/`. (After `resource` extraction, `ResourceServiceImpl` won't be in `common` anymore, but `statistic` service impls still import from `core/repository/`.)

4. **`core/listener/dto/`** -- no cross-module imports found. **SAFE to remove.**

5. **`user/repository/`** -- imported by **11 non-user files** (`configuration/AuthenticationGraphQlInterceptor`, `notification/` services, `core/` services, `common/file/ResourceServiceImpl`). **WILL BREAK.** `@NamedInterface` MUST be kept on `user/repository/`.

6. **`user/controller/converter/`** -- imported only by `configuration/WebConfiguration.java`. **SAFE to remove** (configuration is filtered from verify).

7. **`notification/controller/converter/`** -- imported only by `configuration/WebConfiguration.java`. **SAFE to remove** (configuration is filtered).

8. **`notification/controller/dto/`** -- imported by **3 non-notification files**: `common/file/controller/ResourceController.java`, `user/controller/FollowController.java`, `configuration/graphql/GraphQLConfig.java`. After `resource` extraction, `ResourceController` moves out of `common`. But `FollowController` in `user/` still imports `DirectMessageChatRoomGraphQLDto` and `ChatRoomMember` from notification. **WILL BREAK for `user/`.**

9. **`notification/service/dto/`** -- imported by **4 non-notification files**: `core/service/impl/GameInvitationServiceImpl.java`, `core/listener/GameNotificationListener.java`, `user/service/impl/FollowServiceImpl.java`, `user/service/FollowRequestService.java`. **WILL BREAK.** `@NamedInterface` MUST be kept.

10. **`statistic/controller/converter/`** -- imported only by `configuration/WebConfiguration.java`. **SAFE to remove** (configuration is filtered).

### 8.2 Packages to KEEP @NamedInterface

**MISSING** from the keep list:
- **`core/controller/factory/`** -- used by `statistic/` (12 controllers) and `notification/NotificationController`
- **`core/repository/`** -- used by `statistic/` (12 service impls) and `resource` (ResourceServiceImpl)
- **`user/repository/`** -- used by `notification/`, `core/`, `configuration/`
- **`notification/service/dto/`** -- used by `core/` and `user/`
- **`notification/controller/dto/`** -- used by `user/FollowController` and `configuration/GraphQLConfig`
- **`notification/service/`** (the parent, not `service/dto/`) -- used by `core/` and `user/` (for `NotificationPublisher`)

**INCORRECT** on the plan's keep list:
- `core/service/` -- the plan says "service interfaces used by `resource` (after Step 7)". After Step 7.4, the game media branch is removed from ResourceController, so `resource` should NOT import from `core/service/` anymore. But `statistic/` and `notification/` DO import from `core/service/`. The keep reason is wrong but the conclusion (keep) is correct.

---

## Step 10: allowedDependencies

**INCORRECT** for multiple modules:

### core
Plan says: `allowedDependencies = {"common", "user", "resource"}`
Actual dependencies:
- `common` -- yes
- `user` -- yes (entity relationships, service calls)
- `resource` -- yes (after Step 7, for `confirmGameMediaUpload`)
- **`notification`** -- MISSING. `core/listener/GameNotificationListener.java` and `core/service/impl/GameInvitationServiceImpl.java` import `NotificationPublisher` and `CreateNotificationRequest` from `notification/service/` and `notification/service/dto/`.
- **`statistic`** -- MISSING. `core/controller/GameSubscriptionController.java` imports `BasketballBoxScoreGraphQLDto` and `BasketballBoxScoreService` from `statistic/`.

Correct: `allowedDependencies = {"common", "user", "resource", "notification", "statistic"}`

### user
Plan says: `allowedDependencies = {"common"}`
Actual dependencies:
- `common` -- yes
- **`notification`** -- MISSING. `user/service/FollowRequestService.java` imports `NotificationRepository`, `NotificationPublisher`, `CreateNotificationRequest` from `notification/`. `user/service/impl/FollowServiceImpl.java` imports `NotificationPublisher`, `CreateNotificationRequest`. `user/controller/FollowController.java` imports `DirectMessageChatRoomGraphQLDto`, `ChatRoomMember`, `ChatRoomMemberRepository` from `notification/`.
- **`core`** -- POSSIBLY still needed after Step 6 depending on how the `Player.user` batch mapping is handled (see Step 6 analysis above).

Correct: `allowedDependencies = {"common", "notification"}` (at minimum)

### notification
Plan says: `allowedDependencies = {"common", "user", "core"}`
**VERIFIED** -- this appears correct based on actual imports.

### statistic
Plan says: `allowedDependencies = {"common", "core", "user"}`
**VERIFIED** -- `statistic/` imports from `common`, `core`, and `user`.

### resource
Plan says: `allowedDependencies = {"common", "user"}`
**INCORRECT** -- needs `notification` for the `MediaChatMessage.resource` batch mapping (unless that resolver is relocated). See Step 7 analysis.

---

## Additional MISSING items

### 1. core <-> notification cycle is not addressed

The plan focuses on the `core <-> user` cycle but completely ignores the `core <-> notification` cycle:
- `core -> notification`: `GameNotificationListener` and `GameInvitationServiceImpl` import `NotificationPublisher` and `CreateNotificationRequest`
- `notification -> core`: `NotificationController` imports `GameGraphQLDto`, `GameInvitationGraphQLDto`, `GameGraphQLDtoFactory`, `Game`, `GameInvitation`, `GameInvitationService`, `GameService`

This is a bidirectional dependency that `verify()` will flag unless both modules list each other in `allowedDependencies` (which Spring Modulith explicitly warns against -- it usually wants acyclic dependencies).

### 2. user <-> notification cycle is not addressed

- `user -> notification`: `FollowRequestService` imports `NotificationRepository`, `NotificationPublisher`, `CreateNotificationRequest`. `FollowServiceImpl` imports `NotificationPublisher`, `CreateNotificationRequest`. `FollowController` imports `DirectMessageChatRoomGraphQLDto`, `ChatRoomMember`, `ChatRoomMemberRepository`.
- `notification -> user`: Many notification files import from `user/` (service, domain, controller/dto).

This is another bidirectional dependency the plan does not mention.

### 3. user/repository/ cross-module access

`user/repository/UserBlockRepository` is imported by `common/security/SecurityUtil.java` (indirectly via `BlockedUserContext`) and `configuration/graphql/AuthenticationGraphQlInterceptor.java`. After the `BlockedUserContext` interface extraction, the `UserBlockRepository` dependency should be contained within the `user/` impl only. But `notification/repository/` imports in `user/` go the other direction -- `user/` imports `notification/repository/NotificationRepository` and `notification/repository/ChatRoomMemberRepository`. These are internal `notification` types and should not be imported cross-module.

### 4. core/service/dto/ needs @NamedInterface kept

`core/service/dto/` is imported by `statistic/service/impl/BasketballBoxScoreServiceImpl.java` and `statistic/listener/BasketballGameListener.java`. The plan's Step 8.3 does not list `core/service/dto/` for removal, but Step 8.2 also does not list it for keeping. Since the plan says to strip "19 existing @NamedInterface annotations" down to minimum, this one must be explicitly kept.

### 5. notification/service/ (parent package) needs @NamedInterface

`notification/service/NotificationPublisher` is imported by `core/` and `user/`. The plan's Step 8.2 does not mention `notification/service/` (it mentions `notification/service/dto/` for removal). `notification/service/` has a `package-info.java` with `@NamedInterface` -- this must be kept.

### 6. ResourceServiceImpl cross-module imports

`common/file/service/impl/ResourceServiceImpl.java` imports from `core/repository/` (specifically `core/repository/GameMediaRepository`) and `user/repository/UserBlockRepository`. After moving to `resource/`, these become cross-module dependencies. The `GameMediaRepository` import is related to the game media branch -- if Step 7.4 removes that branch, this dependency goes away. But verify this is fully addressed.

### 7. Configuration module

The plan filters `configuration` from `verify()` but never adds `@ApplicationModule` `package-info.java` to `configuration/`. Step 2.3 lists it, which is correct, but Step 10 does not include `allowedDependencies` for `configuration/`. Since it's filtered from `verify()`, this is technically fine but should be noted for clarity.

---

## Summary of critical issues

| # | Severity | Step | Issue |
|---|----------|------|-------|
| 1 | **CRITICAL** | 1.2 | `SecurityUtil` imports `PlaygroundPrincipalJwtAuthenticationConverter` -- moving converter to `configuration/` creates `common -> configuration` dependency |
| 2 | **CRITICAL** | 3.2 | `GameVisibility` is imported by `common/security/ResourceAttributeEnrichers` -- cannot move to `core/domain/` |
| 3 | **CRITICAL** | 3.5 | `ChatRoomRole` is imported by `common/security/ResourceAttributeEnrichers` -- cannot move to `notification/domain/` without creating `common -> notification` |
| 4 | **CRITICAL** | 6.2 | Resolver is `@BatchMapping` (not `@SchemaMapping`) with **two** methods plus a private helper -- plan misidentifies the pattern |
| 5 | **CRITICAL** | 6.2 | `Player.user` batch mapping at line 170 also imports `PlayerGraphQLDto` -- keeps `user -> core` alive |
| 6 | **CRITICAL** | 8.3 | Removing `@NamedInterface` from `core/controller/factory/`, `core/repository/`, `user/repository/`, `notification/service/dto/`, `notification/controller/dto/` will break cross-module access |
| 7 | **CRITICAL** | 10 | `core` needs `notification` and `statistic` in `allowedDependencies` |
| 8 | **CRITICAL** | 10 | `user` needs `notification` in `allowedDependencies` |
| 9 | **HIGH** | -- | `core <-> notification` bidirectional cycle is not addressed |
| 10 | **HIGH** | -- | `user <-> notification` bidirectional cycle is not addressed |
| 11 | **HIGH** | 7 | `resource` module needs `notification` dependency for `MediaChatMessage.resource` batch mapping |
| 12 | **MEDIUM** | 4.2 | Header says "15 records" but list contains 17 |
| 13 | **MEDIUM** | 5.2 | `UserBlockedException` is imported by `core/` -- moving to `user/exception/` is technically allowed but may be surprising |
| 14 | **LOW** | 1.1 | Import count is 119 files, not "~130" |
