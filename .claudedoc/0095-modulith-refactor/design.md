# Spring Modulith Refactoring Plan (v4)

Revised after [architect review](design-review-v1.md), [v2 review](design-review-v2.md), and [implementation plan review](implementation-plan-review.md).

## Problem

Spring Modulith is installed but not enforced. Module boundaries exist on paper but are never checked. The `common` module has accumulated domain types, error records, and even a full sub-module (`file/`) that belong in feature modules.

## Four compounding gaps

### A. No `@ApplicationModule` on feature modules

Only `common` has a root-level `package-info.java` with `@ApplicationModule(type = OPEN)`. The four feature modules (`core`, `user`, `notification`, `statistic`) have no root-level module declaration. Spring Modulith can't see them as bounded modules.

### B. `common` is `OPEN` when it should be `CLOSED`

`@ApplicationModule(type = OPEN)` is a legacy migration escape hatch, not a permanent shared kernel strategy. Per Spring Modulith docs, OPEN modules "hint at sub-optimal modularization." The correct approach is CLOSED + selective `@NamedInterface` to control what `common` exposes.

Note: `@Modulithic(sharedModules = "common")` only affects `@ApplicationModuleTest` bootstrap (auto-includes the module in test context scanning). It does **not** affect `verify()` or exempt `common` from `allowedDependencies` checks. Every module that depends on `common` must list it in `allowedDependencies`.

### C. Every subpackage is `@NamedInterface` (19 total)

Every `controller.dto`, `service`, `domain`, `repository` package is exposed. This is equivalent to making everything public -- there's no distinction between a module's internal implementation and its external API.

### D. Zero verification tests

`spring-modulith-starter-test` is in `build.gradle.kts` but there's no test calling `ApplicationModules.of(...)`. Module boundaries are never checked at build time.

## `common` is three things pretending to be one

| What's in `common` | What it actually is | Where it should live |
|---|---|---|
| `domain/AbstractAuditingEntity`, `Scrollable`, geo types | Shared infrastructure | `common` (correct) |
| `security/`, `repository/keyset/`, `util/`, `api/GraphQLScrollUtil` | Shared infrastructure | `common` (correct) |
| `exception/ResourceNotFoundException`, `UnauthenticatedException` | Generic exceptions | `common` (correct) |
| `common/core/` -- 4 cross-module enums (`SportType`, `GameStatus`, `GameRole`, `GameVisibility`) | **Shared kernel types** used by multiple modules | `common` (correct, but rename package) |
| `common/core/` -- 8 single-owner enums (`MediaSource`, etc.) | **Core domain types** | `core/domain/` |
| `common/notification/` -- `ChatRoomRole`, `NotificationTemplate` | **Notification domain types** | `notification/domain/` (`ChatRoomRole` stays in `common/shared/` -- see below) |
| `common/controller/dto/error/` -- 36 single-owner error records | **Per-module error types** dumped in one place | Each module owns its own errors |
| `common/controller/dto/error/` -- 4 cross-module error records | **Shared error types** used by 2+ modules | `common` (pragmatic) |
| `common/file/` -- ResourceController, ResourceService, S3Client, repository | **A full module** with controller + service + repo + domain | Separate `resource` module |
| `common/exception/` -- `AlreadyInvitedException`, `UserBlockedException`, etc. | **Core/user domain exceptions** | Their respective modules |

## Hidden dependency: `common -> user` via `PlaygroundPrincipal`

**This is the most critical issue in the entire refactoring.**

`PlaygroundPrincipal` lives in `user/` base package but is imported by ~130 files across every module. Worse, `common/security/` imports it:

- `SecurityUtil.java` imports `PlaygroundPrincipal`, `BlockedUserContext`
- `AuthenticationResult.java` imports `PlaygroundPrincipal`
- `PlaygroundPrincipalJwtAuthenticationConverter.java` imports `PlaygroundPrincipal`, `PlaygroundUser`, `PlaygroundUserService`

Since every module depends on `common`, this creates transitive circular dependencies everywhere. `PlaygroundPrincipal` is a JWT claims record -- it's a security concept, not a user-domain concept. It must move to `common/security/` as the very first step.

## Cross-module dependency matrix (src/main/java only)

| Source \ Target | common | core | user | notification | statistic |
|---|---|---|---|---|---|
| **common** | -- | **4 files** (ResourceController -> GameMediaService) | **3 files** (security -> PlaygroundPrincipal) | 0 | 0 |
| **core** | heavy (enums, errors, file, security) | -- | 24 files | 5 files | 2 files |
| **user** | heavy | 60 files | -- | 24 files | 6 files |
| **notification** | heavy | 5 files | 6 files | -- | 0 |
| **statistic** | heavy | 7 files | 6 files | 0 | -- |

Notable:
- `core <-> user` is circular (24 imports each direction, but asymmetric -- see cycle-breaking section)
- `common -> core` exists (ResourceController imports GameMediaService)
- `common -> user` exists (security imports PlaygroundPrincipal)

## Entity-level JPA cross-module relationships

These are real dependencies that `verify()` will flag. They must be acknowledged as allowed dependencies:

**`core -> user` (intentional, one-way):**
- `GameMedia.addedBy` -> `PlaygroundUser`
- `GameMember.playgroundUser` -> `PlaygroundUser`
- `GameInvitation.invitee` / `inviter` -> `PlaygroundUser`

**`user -> core` (bidirectional, must be removed):**
- `PlaygroundUser.player` -> `Player` (reverse JPA mapping)

**`resource -> user` (intentional, one-way):**
- `ResourceMetadata.user` -> `PlaygroundUser`

## Proposed structure

```
playground/
  common/                         # CLOSED shared kernel -- infrastructure only
    domain/                       # AbstractAuditingEntity, Scrollable, geo types
    shared/                       # Cross-module enums: SportType, GameStatus, GameRole, GameVisibility, ChatRoomRole
    exception/                    # Only generic: ResourceNotFoundException, UnauthenticatedException
    security/                     # Cerbos, JWT, PermissionService, PlaygroundPrincipal
    repository/                   # Keyset pagination infrastructure
    api/                          # GraphQL scroll utils, sort DTOs, geo DTOs
    controller/dto/error/         # Only cross-module errors (4 records)
    util/                         # Generic utilities

  resource/                       # NEW MODULE: extracted from common/file
    controller/                   # ResourceController (no game media branch)
    domain/                       # ResourceMetadata, ResourceOwnerType, etc.
    repository/                   # ResourceMetadataRepository
    service/                      # ResourceService, S3StorageClient
    Allowed dependencies: common, user
    Note: ResourceController has a @BatchMapping(typeName = "MediaChatMessage") that imports from notification/. This resolver must move to notification/ during the extraction to keep resource free of notification dependency.

  core/                           # @ApplicationModule -- game management
    domain/                       # Game, Player, GameMedia + single-owner enums
    controller/                   # + confirmGameMediaUpload lives here now
    controller/dto/error/         # module-internal errors
    exception/                    # InvalidGameStatusTransitionException, etc.
    ...
    Allowed dependencies: common, user, resource

  user/                           # @ApplicationModule -- user management
    domain/                       # PlaygroundUser, Follow, etc.
    controller/dto/error/         # SelfActionError, BlockNotFoundError, etc.
    ...
    Allowed dependencies: common, core :: controller.dto

  notification/                   # @ApplicationModule -- chat + notifications
    domain/                       # + NotificationTemplate (ChatRoomRole stays in common/shared/)
    controller/dto/error/         # ChatRoomNotFoundError, MessageNotEditableError, etc.
    ...
    Allowed dependencies: common, user, core

  statistic/                      # @ApplicationModule -- sport statistics
    controller/dto/error/         # module-internal errors only
    ...
    Allowed dependencies: common, core, user

  configuration/                  # @ApplicationModule -- Spring wiring, filtered from verify()
```

## What changes

| Change | Effect |
|---|---|
| Move `PlaygroundPrincipal` to `common/security/` | Breaks `common -> user` transitive cycle; ~130 import updates |
| Move `PlaygroundPrincipalJwtAuthenticationConverter` to `configuration/`. First extract `ROLE_PREFIX` constant to `common/security/SecurityConstants.java` and change `SecurityUtil.extractAuthenticationResult()` parameter from concrete converter type to `Converter<Jwt, AbstractAuthenticationToken>` | Removes `common/security/` dependency on `PlaygroundUserService` |
| Move `BlockedUserContext` interface to `common/security/`, keep impl in `user` | Dependency inversion for blocked-user checks |
| Change `common` from OPEN to CLOSED with selective `@NamedInterface` | Only expose what other modules actually need |
| Add `@ApplicationModule` to all modules including `configuration` | Spring Modulith recognizes them; `configuration` filtered from `verify()` |
| Keep cross-module enums (`SportType`, `GameStatus`, `GameRole`, `GameVisibility`, `ChatRoomRole`) in `common/shared/` | Shared kernel pattern; all imported by `common/security/ResourceAttributeEnrichers` -- moving them would create `common -> core` or `common -> notification` |
| Move 7 single-owner enums from `common/core/` to `core/domain/` | Core owns its domain types |
| Move `GameLifecycleEvent` to `core/domain/` | Core-only: used in single file `GameLifecycleServiceImpl` |
| Move `NotificationTemplate` from `common/notification/` to `notification/domain/` | Notification owns its domain types |
| Move 36 single-owner error records to their owning modules | Each module owns its errors |
| Keep 4 cross-module error records in `common/controller/dto/error/` | Pragmatic: avoids `@NamedInterface` wiring for 4 records |
| Extract `common/file/` into a `resource` module | Clean module with its own boundary |
| Move domain exceptions from `common/exception/` to owning modules | `AlreadyInvitedException` -> `core`, `UserBlockedException` -> `user`, etc. |
| Break `core <-> user` cycle: remove bidirectional JPA mapping + relocate GraphQL resolver | No events needed -- simpler and correct |
| Strip 19 existing `@NamedInterface` annotations down to only what's needed | Enforce internal vs external API |
| Add diagnostic `ModularityTests` early; enable `verify()` last | Diagnostic first, enforce last |
| Every module lists `common` in `allowedDependencies` | `sharedModules` doesn't exempt from `verify()` checks |
| Filter `configuration` from `verify()` via predicate | Config module imports from everywhere -- expected for Spring wiring |

## Error record ownership map

Total: 40 error records in `common/controller/dto/error/`.

### Stay in `common/controller/dto/error/` (4 cross-module records)

- `GameNotFoundError` (used by `core` and `statistic`)
- `InvalidSportTypeError` (used by `core` and `statistic`)
- `UserNotFoundError` (used by `core`, `notification`, and `user`)
- `UserBlockedError` (used by `core` and `notification`)

### -> `core/controller/dto/error/` (15 records)

- `InvalidSportConfigError`
- `InvalidDateRangeError`
- `InvalidGameStatusTransitionError`
- `PlayerNotFoundError`
- `ParticipantNotFoundError`
- `TeamInstanceNotFoundError`
- `InvalidParticipantTypeError`
- `GameMediaNotFoundError`
- `GameNotInProgressError`
- `DuplicateMediaError`
- `UrlResolutionError`
- `RateLimitedError`
- `AlreadyInvitedError`
- `AlreadyParticipantError`
- `InvitationNotFoundError`
- `InvalidInvitationStatusError`
- `GameCompleteError`

### -> `user/controller/dto/error/` (7 records)

- `SelfActionError`
- `BlockNotFoundError`
- `MutualFollowRequiredError`
- `FollowRequestNotFoundError`
- `FollowRequestAlreadyExistsError`
- `NotFollowRequestTargetError`
- `NotFollowRequestRequesterError`

### -> `notification/controller/dto/error/` (10 records)

- `ChatRoomNotFoundError`
- `ChatMessageNotFoundError`
- `DirectMessageNotAllowedError`
- `EmptyChatRoomError`
- `CannotRemoveOwnerError`
- `InsufficientRoleError`
- `InvalidRoleTransitionError`
- `OwnerCannotLeaveError`
- `MessageNotEditableError`
- `NotificationNotFoundError`

### -> `resource/controller/dto/error/` (2 records)

- `ResourceNotFoundError`
- `InvalidUploadContextError`

Note: `ResultUnionTypeResolverConfiguration` resolves GraphQL union types by class simple name (`getSimpleName()`), not by package. Moving error records to different packages will not break type resolution.

## Domain exception ownership map

### -> `core/exception/`

- `AlreadyInvitedException`
- `AlreadyParticipantException`
- `GameCompleteException`
- `InvalidGameStatusTransitionException`
- `InvalidInvitationStatusException`

### -> `user/exception/`

- `UserBlockedException`

### Stay in `common/exception/`

- `ResourceNotFoundException` (generic, used by `resource` and others)
- `UnauthenticatedException` (generic, used by security layer)

## Enum ownership map

### Stay in `common/shared/` (cross-module enums)

Renamed from `common/core/` to `common/shared/` for clarity.

- `SportType` (used by `core`, `statistic`, `user`)
- `GameStatus` (used by `core`, `common`)
- `GameRole` (used by `core`, `common/security/ResourceAttributeEnrichers`)
- `GameVisibility` (used by `core`, `common/security/ResourceAttributeEnrichers`)
- `ChatRoomRole` (used by `notification`, `common/security/ResourceAttributeEnrichers`)

`GameRole`, `GameVisibility`, and `ChatRoomRole` stay in `common` because `ResourceAttributeEnrichers` (in `common/security/`) imports them. Moving them to their respective modules would create `common -> core` or `common -> notification` dependencies.

### -> `core/domain/` (single-owner enums, 7 total + `GameLifecycleEvent`)

- `StatEntryMode`
- `ParticipationType`
- `MediaSource`
- `MediaType`
- `LivestreamSource`
- `UrlResolutionErrorCode`
- `GameInvitationStatus`
- `GameLifecycleEvent` (core-only: single usage in `GameLifecycleServiceImpl`)

### -> `notification/domain/`

- `NotificationTemplate` (used by `notification` and `core` listener -- expose via `@NamedInterface`)

## Breaking the `core <-> user` cycle

### The cycle is asymmetric

**`core -> user` (50+ imports, structural):** Entity relationships (`GameMember -> PlaygroundUser`, `GameInvitation -> PlaygroundUser`), service calls (`PlaygroundUserService`, `FollowService`, `BlockedUserService`), controller DTOs (`UserGraphQLDto`). This is the natural dependency direction -- games reference users.

**`user -> core` (4 imports in 2 files, removable):**
1. `PlaygroundUser.player` -- bidirectional `@OneToOne(mappedBy = "playgroundUser")` JPA mapping
2. `UserController` imports `PlayerGraphQLDto`, `Player`, `PlayerService` -- to resolve `User.player` GraphQL field

### How to break it (no events needed)

1. **Remove `PlaygroundUser.player` bidirectional mapping.** `Player` already has a `@OneToOne` reference to `PlaygroundUser`. The reverse mapping is only used for the GraphQL field resolver. Remove it.

2. **Move the `User.player` and `CurrentUser.player` batch mappings to `core`'s `PlayerController`.** These are `@BatchMapping` methods (not `@SchemaMapping`) -- both must move along with the private `getPlayer()` helper. The replacement must remain `@BatchMapping` to prevent N+1 queries.

3. **The `Player.user` `@BatchMapping` at `UserController:170` resolves `User` on `Player`.** It imports `PlayerGraphQLDto` from `core/`. This method stays in `UserController` because resolving users is `user/`'s responsibility -- but it creates a `user -> core` import for the DTO. Accept this as an allowed dependency (`user -> core :: controller.dto`) via `@NamedInterface`.

4. **Establish allowed dependency:** `core -> user` (one-way). `user -> core :: controller.dto` (narrow, for `Player.user` batch mapping only).

Allowed dependencies for `user`: `common`, `core :: controller.dto`

Events are for fire-and-forget side effects, not for synchronous GraphQL field resolution. The existing event pattern (`UserCreatedApplicationEvent` published by `user`, consumed by `core`'s `PlayerAutoCreationListener`) is the correct use of events and stays unchanged.

## Additional cycles: notification entanglement

Two more bidirectional cycles exist that `verify()` will flag:

### core <-> notification
- `core -> notification`: `GameNotificationListener` and `GameInvitationServiceImpl` import `NotificationPublisher`, `CreateNotificationRequest` from `notification/service/`
- `notification -> core`: `NotificationController` imports `GameGraphQLDto`, `GameInvitationGraphQLDto`, `GameGraphQLDtoFactory`, `Game`, `GameInvitation`, `GameService` from `core/`

### user <-> notification
- `user -> notification`: `FollowServiceImpl` and `FollowRequestService` import `NotificationPublisher`, `CreateNotificationRequest`. `FollowController` imports `DirectMessageChatRoomGraphQLDto`, `ChatRoomMemberRepository` from `notification/`
- `notification -> user`: Multiple notification files import user types (natural direction)

### Breaking strategy: Spring events

Both `core -> notification` and `user -> notification` are fire-and-forget notification publishing. Replace direct `NotificationPublisher` calls with `ApplicationEventPublisher.publishEvent()` using event records defined in the publishing module. The `notification` module listens via `@ApplicationModuleListener`.

**Why not move `NotificationPublisher` to `common`?** That would put notification-domain concepts in the shared kernel, recreating the problem this refactoring solves. `common` is infrastructure only.

**Why Spring events are future-proof:** Spring Modulith has built-in event externalization (`spring-modulith-events-kafka`, `spring-modulith-events-amqp`, etc.). Publishers keep using `applicationEventPublisher.publishEvent()`. When moving to a message broker, add the externalization dependency and annotate events with `@Externalized` -- zero publisher call sites change. This is the canonical Spring Modulith pattern for inter-module communication.

After event conversion:
- `core -> notification` is eliminated. Dependency becomes one-way: `notification -> core`.
- `user -> notification` notification publishing is eliminated. For `FollowController`'s DM check (`DirectMessageChatRoomGraphQLDto`, `ChatRoomMemberRepository`), move that GraphQL field resolution to `notification/` module.

## `common` `@NamedInterface` map

After switching `common` to CLOSED, these packages get `@NamedInterface`:

| Package | Exposes | Consumers |
|---|---|---|
| `common/domain/` | `AbstractAuditingEntity`, `Scrollable`, geo types | All modules |
| `common/shared/` | `SportType`, `GameStatus`, `GameRole`, `GameVisibility`, `ChatRoomRole` | `core`, `statistic`, `user`, `notification` |
| `common/exception/` | `ResourceNotFoundException`, `UnauthenticatedException` | All modules |
| `common/security/` | `SecurityUtil`, `PermissionService`, `PlaygroundPrincipal`, `BlockedUserContext` (interface), `AuthenticationResult` | All modules |
| `common/api/` | `GraphQLScrollUtil`, sort DTOs, geo DTOs | All modules |
| `common/repository/keyset/` | Keyset pagination utilities | All modules |
| `common/util/` | Generic utilities | All modules |
| `common/controller/dto/error/` | 4 cross-module error records | `core`, `notification`, `statistic`, `user` |

Packages that stay **internal** (no `@NamedInterface`):
- `common/security/queryplan/` -- internal Cerbos query plan implementation
- `common/security/service/impl/` -- `PermissionServiceImpl`
- `common/file/` -- moves to `resource` module entirely

## Sequencing

Each step should compile and pass tests before moving to the next.

### Step 1: Move `PlaygroundPrincipal` and security dependencies

Move `PlaygroundPrincipal` from `user/` to `common/security/`. Move `PlaygroundPrincipalJwtAuthenticationConverter` to `configuration/`. Extract `BlockedUserContext` interface to `common/security/`, keep implementation in `user`. This breaks the `common -> user` dependency. ~130 import updates for `PlaygroundPrincipal` alone (mechanical find-and-replace).

### Step 2: Configure module declarations and diagnostic test

Change `common` from `OPEN` to `CLOSED`. Add selective `@NamedInterface` to `common` packages per the map above. Add `@ApplicationModule` root `package-info.java` to `core`, `user`, `notification`, `statistic`, `configuration`. Add `@Modulithic(sharedModules = "common")` to `PlaygroundApplication` for test bootstrap convenience. Add diagnostic `ModularityTests` (print module structure, no `verify()` yet):

```java
@Test
void printModuleStructure() {
    ApplicationModules modules = ApplicationModules.of(PlaygroundApplication.class);
    modules.forEach(System.out::println);
}
```

Note: `sharedModules` only affects `@ApplicationModuleTest` bootstrap. It does NOT exempt `common` from `allowedDependencies` checks during `verify()`. Every module must list `"common"` in its `allowedDependencies` in the final step.

### Step 3: Move enums to correct locations

Rename `common/core/` to `common/shared/`. Keep 5 enums there (`SportType`, `GameStatus`, `GameRole`, `GameVisibility`, `ChatRoomRole`). Move 7 single-owner enums + `GameLifecycleEvent` to `core/domain/`. Move `NotificationTemplate` to `notification/domain/`. Expose `core/domain/` and `notification/domain/` via `@NamedInterface`. ~100 import updates.

### Step 4: Move error records to owning modules

36 single-owner records move to their module's `controller/dto/error/`. 4 cross-module records stay in `common/controller/dto/error/`. ~20 files with import updates. `ResultUnionTypeResolverConfiguration` is unaffected (resolves by simple class name).

### Step 5: Move domain exceptions to owning modules

5 exceptions to `core/exception/`, 1 to `user/exception/`. Small change.

### Step 6: Break `core <-> user` cycle

Remove `PlaygroundUser.player` bidirectional JPA mapping. Move `User.player` and `CurrentUser.player` `@BatchMapping` methods (plus the private `getPlayer()` helper) from `UserController` to `core`'s `PlayerController`. Accept `user -> core :: controller.dto` as an allowed narrow dependency for the `Player.user` batch mapping. No events needed.

### Step 7: Extract `resource` module from `common/file/`

Move `common/file/` to a new top-level `resource/` package. Add `@ApplicationModule`. This includes the `ConfirmUploadResult` fix from the [GraphQL schema review](graphql-schema-review.md) (in same directory) item #2 -- remove the game media branch from `ResourceController`, add `confirmGameMediaUpload` mutation to `core`. Note: `resource` depends on `user` at the entity level (`ResourceMetadata.user -> PlaygroundUser`).

### Step 8: Strip `@NamedInterface` to minimum

Remove the 19 existing `@NamedInterface` annotations that expose everything. Only add `@NamedInterface` to packages that other modules actually need. Each module's `controller/`, `service/impl/`, `repository/` become truly internal.

### Step 9: Enable `verify()` in `ModularityTests`

The victory lap. Update `ModularityTests` to call:

```java
@Test
void verifyModularity() {
    ApplicationModules.of(PlaygroundApplication.class,
            ArchBase.Predicates.resideInAPackage("com.wilton.playground.configuration.."))
        .verify();
}
```

The `configuration` module is filtered from verification because it's Spring wiring that naturally imports from every module. If all previous steps are done correctly, this passes on the first run.

### Step 10: Configure `allowedDependencies` on all modules

Explicitly declare each module's allowed dependencies to lock down the dependency graph. Every module must include `"common"` since `sharedModules` does not exempt it from `allowedDependencies` checks.

```java
// core/package-info.java — notification eliminated via events
@ApplicationModule(allowedDependencies = {"common", "user", "resource"})

// user/package-info.java — needs core for Player.user DTO
@ApplicationModule(allowedDependencies = {"common", "core :: controller.dto"})

// notification/package-info.java
@ApplicationModule(allowedDependencies = {"common", "user", "core"})

// statistic/package-info.java
@ApplicationModule(allowedDependencies = {"common", "core", "user"})

// resource/package-info.java
@ApplicationModule(allowedDependencies = {"common", "user"})
```

Any future cross-module import that isn't in this list will fail `verify()`.
