# Modulith Refactoring Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Enforce Spring Modulith module boundaries by moving misplaced types to their owning modules, extracting a `resource` module, breaking the `core <-> user` cycle, and enabling `verify()` at build time.

**Architecture:** This is a structural refactoring -- no new features, no schema changes (except the `ConfirmUploadResult` fix). Every step is compile-and-test before proceeding. The design doc covers the "why"; this plan covers the "what" file-by-file.

**Tech Stack:** Java 25, Spring Boot 4, Spring Modulith 2.0.3, Spring Data JPA, Spring GraphQL, PostgreSQL 18, JUnit 5 + Mockito, Testcontainers

---

## Reference Documents

- **Design:** `.claudedoc/0095-modulith-refactor/design.md`
- **Design Review v1:** `.claudedoc/0095-modulith-refactor/design-review-v1.md`
- **Design Review v2:** `.claudedoc/0095-modulith-refactor/design-review-v2.md`
- **GraphQL Schema Review:** `.claudedoc/0095-modulith-refactor/graphql-schema-review.md`
- **Project Conventions:** `CLAUDE.md`

These documents contain the complete specification. Read them in full before starting any task.

---

## Step 1: Move `PlaygroundPrincipal` and security dependencies

**Why:** `PlaygroundPrincipal` lives in `user/` but is imported by ~130 files including `common/security/`. This creates a transitive `common -> user` dependency that breaks the shared kernel model.

- [ ] 1.1 Move `PlaygroundPrincipal.java` from `src/main/java/com/wilton/playground/user/PlaygroundPrincipal.java` to `src/main/java/com/wilton/playground/common/security/PlaygroundPrincipal.java`. Update all ~130 import statements from `com.wilton.playground.user.PlaygroundPrincipal` to `com.wilton.playground.common.security.PlaygroundPrincipal`. This is a mechanical find-and-replace across both `src/main/java` and `src/test/java`.

- [ ] 1.2a Extract `ROLE_PREFIX` constant from `PlaygroundPrincipalJwtAuthenticationConverter` to a new `common/security/SecurityConstants.java` class. Update the static import in `SecurityUtil.java`.

- [ ] 1.2b Change `SecurityUtil.extractAuthenticationResult()` and `SecurityUtil.extractPrincipalFromToken()` parameter type from `PlaygroundPrincipalJwtAuthenticationConverter` to `Converter<Jwt, AbstractAuthenticationToken>`. Update all callers.

- [ ] 1.2c Now move `PlaygroundPrincipalJwtAuthenticationConverter.java` from `src/main/java/com/wilton/playground/common/security/PlaygroundPrincipalJwtAuthenticationConverter.java` to `src/main/java/com/wilton/playground/configuration/security/PlaygroundPrincipalJwtAuthenticationConverter.java`. No `common/` files reference it anymore. Update imports in any file that references it (likely `SecurityConfig` in `configuration/`). This class imports `PlaygroundUser`, `PlaygroundUserService`, and `PlaygroundUserRepository` from `user/` -- moving it to `configuration/` is correct because `configuration/` naturally imports from all modules.

- [ ] 1.3 Extract `BlockedUserContext` interface to `common/security/`. Currently `BlockedUserContext` is a concrete class in `user/` with ~81 consumers. Create an interface in `common/security/BlockedUserContext.java` with `getBlockedUserIds()`, `isBlocked(String)`, and the static `empty()`/`orEmpty()` factory methods (as static methods on the interface). Keep the implementation in `user/`. Update all ~81 consumers to use the interface type from `common/security/` instead of the concrete class from `user/`.

- [ ] 1.4 Run `./gradlew test` -- all tests must pass. Run `./gradlew spotlessApply` to fix formatting.

---

## Step 2: Configure module declarations and diagnostic test

**Why:** Spring Modulith needs `@ApplicationModule` on each module to recognize boundaries. The diagnostic test prints the module structure without enforcing.

- [ ] 2.1 Change `common/package-info.java` from `@ApplicationModule(type = ApplicationModule.Type.OPEN)` to `@ApplicationModule(type = ApplicationModule.Type.CLOSED)`.

- [ ] 2.2 Add `@NamedInterface` `package-info.java` to these `common/` sub-packages (if not already present). Each file should contain `@NamedInterface` and the package declaration:
  - `common/domain/`
  - `common/security/`
  - `common/exception/`
  - `common/api/`
  - `common/repository/keyset/`
  - `common/util/`
  - `common/controller/dto/error/`
  - `common/core/` (will be renamed to `common/shared/` in Step 3)

- [ ] 2.3 Create root-level `package-info.java` with `@ApplicationModule` for each feature module:
  - `src/main/java/com/wilton/playground/core/package-info.java`
  - `src/main/java/com/wilton/playground/user/package-info.java`
  - `src/main/java/com/wilton/playground/notification/package-info.java`
  - `src/main/java/com/wilton/playground/statistic/package-info.java`
  - `src/main/java/com/wilton/playground/configuration/package-info.java`

- [ ] 2.4 Add `@Modulithic(sharedModules = "common")` to `PlaygroundApplication.java`. This is for `@ApplicationModuleTest` bootstrap convenience only -- it does NOT exempt `common` from `allowedDependencies` checks.

- [ ] 2.5 Create `src/test/java/com/wilton/playground/ModularityTests.java`:
  ```java
  package com.wilton.playground;

  import org.junit.jupiter.api.Test;
  import org.springframework.modulith.core.ApplicationModules;

  class ModularityTests {
      @Test
      void printModuleStructure() {
          ApplicationModules modules = ApplicationModules.of(PlaygroundApplication.class);
          modules.forEach(System.out::println);
      }
  }
  ```

- [ ] 2.6 Run `./gradlew test --tests "com.wilton.playground.ModularityTests"` -- inspect the output to confirm all modules are detected. Run `./gradlew spotlessApply`.

---

## Step 3: Move enums to correct locations

**Why:** `common/core/` contains 12 enums. 5 are genuinely cross-module (stay in shared kernel), 7 belong to their owning modules.

- [ ] 3.1 Rename package `common/core/` to `common/shared/`. This means renaming the directory and updating the `package` declaration and all imports for all 12 files. Update the `@NamedInterface` `package-info.java` from `common/core/` to `common/shared/`. ~100 import updates across both `src/main/java` and `src/test/java`. After this step, 5 enums stay in `common/shared/`, and 7 enums + `GameLifecycleEvent` (= 8 types) move to `core/domain/`.

- [ ] 3.2 Move 7 single-owner enums from `common/shared/` to `core/domain/`:
  - `StatEntryMode.java`
  - `ParticipationType.java`
  - `MediaSource.java`
  - `MediaType.java`
  - `LivestreamSource.java`
  - `UrlResolutionErrorCode.java`
  - `GameInvitationStatus.java`

  Update package declarations and all imports. These are used only by `core/` (and `configuration/` for GraphQL type resolution). Note: `GameVisibility` stays in `common/shared/` (see Step 3.4).

- [ ] 3.3 Move `GameLifecycleEvent.java` from `common/shared/` to `core/domain/`. It is used in a single file (`GameLifecycleServiceImpl.java`).

- [ ] 3.4 Five enums stay in `common/shared/`:
  - `SportType` (used by `core`, `statistic`, `user`)
  - `GameStatus` (used by `core`, `common`)
  - `GameRole` (used by `core`, `common/security/ResourceAttributeEnrichers`)
  - `GameVisibility` (used by `core`, `common/security/ResourceAttributeEnrichers`)
  - `ChatRoomRole` (used by `notification`, `common/security/ResourceAttributeEnrichers`)

- [ ] 3.5 Move `common/notification/NotificationTemplate.java` to `notification/domain/NotificationTemplate.java`. Update imports. Add `@NamedInterface` to `notification/domain/` package-info (if `NotificationTemplate` is used by `core` listener, it needs to be exposed). Note: `ChatRoomRole` stays in `common/shared/` (see Step 3.4) -- move it from `common/notification/` to `common/shared/` as part of the package consolidation.

- [ ] 3.6 Add `@NamedInterface` `package-info.java` to `core/domain/` so that other modules (`statistic`, `configuration`) can import the enums that moved there.

- [ ] 3.7 Run `./gradlew test`. Run `./gradlew spotlessApply`.

---

## Step 4: Move error records to owning modules

**Why:** 40 error records in `common/controller/dto/error/` should live in their owning modules. 4 cross-module records stay in `common`.

- [ ] 4.1 **4 records stay** in `common/controller/dto/error/`:
  - `GameNotFoundError`
  - `InvalidSportTypeError`
  - `UserNotFoundError`
  - `UserBlockedError`

- [ ] 4.2 Move **17 records** to `core/controller/dto/error/` (create directory if needed):
  `InvalidSportConfigError`, `InvalidDateRangeError`, `InvalidGameStatusTransitionError`, `PlayerNotFoundError`, `ParticipantNotFoundError`, `TeamInstanceNotFoundError`, `InvalidParticipantTypeError`, `GameMediaNotFoundError`, `GameNotInProgressError`, `DuplicateMediaError`, `UrlResolutionError`, `RateLimitedError`, `AlreadyInvitedError`, `AlreadyParticipantError`, `InvitationNotFoundError`, `InvalidInvitationStatusError`, `GameCompleteError`.
  Update package declarations and imports. Add `@NamedInterface` to `core/controller/dto/error/` only if any other module imports these (check first -- they should be core-internal).

- [ ] 4.3 Move **7 records** to `user/controller/dto/error/`:
  `SelfActionError`, `BlockNotFoundError`, `MutualFollowRequiredError`, `FollowRequestNotFoundError`, `FollowRequestAlreadyExistsError`, `NotFollowRequestTargetError`, `NotFollowRequestRequesterError`.

- [ ] 4.4 Move **10 records** to `notification/controller/dto/error/`:
  `ChatRoomNotFoundError`, `ChatMessageNotFoundError`, `DirectMessageNotAllowedError`, `EmptyChatRoomError`, `CannotRemoveOwnerError`, `InsufficientRoleError`, `InvalidRoleTransitionError`, `OwnerCannotLeaveError`, `MessageNotEditableError`, `NotificationNotFoundError`.

- [ ] 4.5 Move **2 records** to a temporary location (will become `resource/controller/dto/error/` in Step 7, for now keep in `common/controller/dto/error/` or move to `common/file/controller/dto/error/`):
  `ResourceNotFoundError`, `InvalidUploadContextError`.

- [ ] 4.6 Verify `ResultUnionTypeResolverConfiguration` still works -- it resolves by `getSimpleName()` not package, so moves should be transparent. Run `./gradlew test`.

---

## Step 5: Move domain exceptions to owning modules

- [ ] 5.1 Move to `core/exception/`:
  - `common/exception/AlreadyInvitedException.java`
  - `common/exception/AlreadyParticipantException.java`
  - `common/exception/GameCompleteException.java`
  - `common/exception/InvalidGameStatusTransitionException.java`
  - `common/exception/InvalidInvitationStatusException.java`

- [ ] 5.2 Move to `user/exception/`:
  - `common/exception/UserBlockedException.java`

- [ ] 5.3 These stay in `common/exception/`:
  - `ResourceNotFoundException`
  - `UnauthenticatedException`

- [ ] 5.4 Update all imports. Run `./gradlew test`. Run `./gradlew spotlessApply`.

---

## Step 6: Break `core <-> user` cycle

**Why:** `user -> core` has exactly 4 imports in 2 files. Breaking this makes the dependency mostly one-way.

- [ ] 6.1 Open `src/main/java/com/wilton/playground/user/domain/PlaygroundUser.java`. Remove the `player` field (`@OneToOne(mappedBy = "playgroundUser") private Player player`), its getter, and its setter. Remove the `import` for `Player`. The `Player` entity already has a `@OneToOne` reference to `PlaygroundUser`.

- [ ] 6.2 Move the `User.player` and `CurrentUser.player` batch mappings from `UserController` to `core`'s `PlayerController`. These are `@BatchMapping` methods (NOT `@SchemaMapping`):
  - `@BatchMapping(typeName = "User", field = "player")` at line 221
  - `@BatchMapping(typeName = "CurrentUser", field = "player")` at line 227
  - The private `getPlayer()` helper method at line 233
  All three must move together. The replacement in `PlayerController` must remain `@BatchMapping` to prevent N+1 queries. Update the method to use `PlayerService` (already available in `PlayerController`).

- [ ] 6.3 The `@BatchMapping(typeName = "Player", field = "user")` at line 170 in `UserController` resolves `User` on `Player`. It imports `PlayerGraphQLDto` from `core/controller/dto/`. This method STAYS in `UserController` because resolving users is `user/`'s responsibility. This creates a minimal `user -> core` dependency for one DTO import. Accept this by adding `core :: controller.dto` to `user`'s `allowedDependencies`. Ensure `core/controller/dto/` has `@NamedInterface`.

- [ ] 6.4 Verify the remaining `user -> core` imports are limited to `PlayerGraphQLDto` only: `grep -r "import com.wilton.playground.core" src/main/java/com/wilton/playground/user/` should show only the `PlayerGraphQLDto` import in `UserController`.

- [ ] 6.5 Run `./gradlew test`. Run `./gradlew spotlessApply`.

---

## Step 6B: Break `core <-> notification` and `user <-> notification` cycles

**Why:** `core` and `user` both directly call `NotificationPublisher` from `notification/`. Meanwhile `notification` imports from both `core` and `user`. These bidirectional cycles will fail `verify()`.

**Why Spring events (not interface extraction to `common`):** Moving `NotificationPublisher` to `common` would put notification-domain concepts in the shared kernel — the exact anti-pattern this refactoring fixes. Spring events are the canonical Spring Modulith pattern for inter-module side effects. They are also future-proof: Spring Modulith's event externalization (`spring-modulith-events-kafka`, `spring-modulith-events-amqp`, etc.) lets you move to a message broker later by adding a dependency and annotating events with `@Externalized` — zero publisher call sites change.

### core -> notification (convert to Spring events)

- [ ] 6B.1 In `core/service/impl/GameInvitationServiceImpl.java`: this directly imports `NotificationPublisher` and `CreateNotificationRequest` from `notification/`. Replace direct calls with `ApplicationEventPublisher.publishEvent()` using a new event record (e.g., `GameInvitationNotificationEvent`) defined in `core/service/dto/`. The `notification` module listens for this event via `@ApplicationModuleListener`.

- [ ] 6B.2 In `core/listener/GameNotificationListener.java`: check if it imports `NotificationPublisher` from `notification/`. If so, apply the same pattern — replace with Spring events. All notification publishing from `core/` should go through `ApplicationEventPublisher`.

- [ ] 6B.3 After conversion, verify: `grep -r "import com.wilton.playground.notification" src/main/java/com/wilton/playground/core/` should return nothing. `core -> notification` is now eliminated.

### user -> notification (convert to Spring events + relocate resolvers)

- [ ] 6B.4 In `user/service/impl/FollowServiceImpl.java` and `user/service/FollowRequestService.java`: replace direct `NotificationPublisher` / `CreateNotificationRequest` calls with Spring events (e.g., `NewFollowerEvent`, `FollowRequestEvent`) defined in `user/service/dto/`. The `notification` module listens.

- [ ] 6B.5 In `user/controller/FollowController.java`: this imports `DirectMessageChatRoomGraphQLDto` and `ChatRoomMemberRepository` from `notification/` to check DM eligibility when unfollowing. Move this GraphQL field resolution to `notification/` module so that `user/` has no `notification` imports.

- [ ] 6B.6 After conversion, verify: `grep -r "import com.wilton.playground.notification" src/main/java/com/wilton/playground/user/` should return nothing. `user -> notification` is now eliminated.

- [ ] 6B.7 Run `./gradlew test`. Run `./gradlew spotlessApply`.

---

## Step 7: Extract `resource` module from `common/file/`

**Why:** `common/file/` is a full module (controller, service, repository, domain, job) that should be standalone. This also fixes the `ConfirmUploadResult` two-success-types issue.

- [ ] 7.1 Create the new module directory: `src/main/java/com/wilton/playground/resource/`. Move all files from `common/file/` to `resource/`, preserving the sub-package structure:
  - `common/file/controller/` -> `resource/controller/`
  - `common/file/domain/` -> `resource/domain/`
  - `common/file/repository/` -> `resource/repository/`
  - `common/file/service/` -> `resource/service/`
  - `common/file/job/` -> `resource/job/`
  Update all package declarations and imports.

- [ ] 7.1b Move the `@BatchMapping(typeName = "MediaChatMessage", field = "resource")` method from `ResourceController` to `notification/` module's chat controller. This method imports `MediaChatMessageGraphQLDto` from `notification/` -- keeping it in `resource/` would create a `resource -> notification` dependency. After moving, `resource/` has no `notification` imports.

- [ ] 7.2 Move `ResourceNotFoundError` and `InvalidUploadContextError` to `resource/controller/dto/error/`.

- [ ] 7.3 Add `resource/package-info.java` with `@ApplicationModule`.

- [ ] 7.4 **Fix `ConfirmUploadResult`** (from GraphQL schema review item #2):
  - In `ResourceController.java` (now in `resource/controller/`): remove the game media branch (the `if (ownerType == GAME)` block in `confirmUpload`). Remove imports of `GameMediaService`, `GameMedia`, `GameMediaGraphQLDto`, `ConfirmGameMediaUploadResponseGraphQLDto`. Remove `GameMediaService` from the constructor.
  - In `resource.graphqls`: simplify the union to `union ConfirmUploadResult = ConfirmUploadResponse | ResourceNotFoundError`.
  - In `game-media.graphqls`: add `input ConfirmGameMediaUploadInput { resourceId: ID! }`, add `union ConfirmGameMediaUploadResult = ConfirmGameMediaUploadResponse | ResourceNotFoundError | GameNotFoundError`, and the `ConfirmGameMediaUploadResponse` type (already exists in this file).
  - In `schema.graphqls`: add `confirmGameMediaUpload(input: ConfirmGameMediaUploadInput!): ConfirmGameMediaUploadResult!` to the Mutation type.
  - In `core`'s `GameMediaController` (or a new method): add `@MutationMapping confirmGameMediaUpload(...)` that calls `resourceService.confirmUpload()` + `gameMediaService.createGameMediaForUpload()`.
  - In `ResultUnionTypeResolverConfiguration.java`: add `wiringBuilder.type("ConfirmGameMediaUploadResult", b -> b.typeResolver(resolver))`.

- [ ] 7.5 Move test files from `common/file/` test packages to `resource/` test packages. Update the `ResourceControllerGraphQlTest` -- remove game media confirm test if present. Add a test for the new `confirmGameMediaUpload` mutation in `core`'s test.

- [ ] 7.6 Run `./gradlew test`. Run `./gradlew spotlessApply`.

---

## Step 8: Strip `@NamedInterface` to minimum

**Why:** 19 existing `@NamedInterface` annotations expose everything. Only keep ones that other modules actually import from.

- [ ] 8.1 For each existing `@NamedInterface` `package-info.java`, check if any other module imports from that package. If not, remove the `@NamedInterface` annotation (the package becomes module-internal).

- [ ] 8.2 Keep `@NamedInterface` on packages that ARE imported cross-module:
  - `core/domain/` -- enums used by `statistic`, `configuration`
  - `core/service/` -- service interfaces used by `resource` (after Step 7)
  - `core/controller/dto/` -- DTOs referenced by `resource`, `user` (after Step 6.3), and `configuration`
  - `core/controller/factory/` -- 12 consumers in `statistic/` + `notification/`
  - `core/repository/` -- 12 consumers in `statistic/`
  - `core/service/dto/` -- consumers in `statistic/`
  - `user/domain/` -- `PlaygroundUser` used by `core`, `notification`, `resource`
  - `user/service/` -- services used by `core`
  - `user/controller/dto/` -- `UserGraphQLDto` used by `core`
  - `user/repository/` -- 11 consumers in `core/`, `notification/`, `configuration/`
  - `notification/domain/` -- `NotificationTemplate` if used by `core` listener
  - `notification/service/` -- `NotificationPublisher` used by event listeners (after Step 6B this may change, but keep for safety)
  - `notification/service/dto/` -- used by `core/` and `user/` (may change after Step 6B events)
  - `notification/controller/dto/` -- used by `user/` and `configuration/`

- [ ] 8.3 Remove `@NamedInterface` from packages that should be internal (verify each):
  - `core/listener/dto/` -- no cross-module consumers
  - `user/controller/converter/` -- only `configuration/` (filtered from verify)
  - `notification/controller/converter/` -- only `configuration/` (filtered)
  - `statistic/controller/converter/` -- only `configuration/` (filtered)
  - `core/controller/converter/` -- only `configuration/` (filtered)

- [ ] 8.4 Run `./gradlew test`. Run `./gradlew spotlessApply`.

---

## Step 9: Enable `verify()` in `ModularityTests`

- [ ] 9.1 Update `ModularityTests.java`:
  ```java
  @Test
  void verifyModularity() {
      ApplicationModules.of(PlaygroundApplication.class).verify();
  }
  ```
  Note: if `configuration` module causes issues (it imports from everywhere), filter it:
  ```java
  ApplicationModules.of(PlaygroundApplication.class,
      ArchBase.Predicates.resideInAPackage("com.wilton.playground.configuration.."))
      .verify();
  ```

- [ ] 9.2 Fix any remaining violations that `verify()` surfaces. These may include internal package access that wasn't caught in Step 8.

- [ ] 9.3 Run `./gradlew test` -- all tests including `ModularityTests.verifyModularity` must pass.

---

## Step 10: Configure `allowedDependencies`

**Why:** Locks down the dependency graph. Any future cross-module import not in the list will fail `verify()`.

- [ ] 10.1 Update each module's `package-info.java` with explicit `allowedDependencies`. Every module MUST include `"common"` since `sharedModules` does not exempt it from checks:
  ```java
  // core/package-info.java — notification dependency eliminated via Spring events in Step 6B
  @ApplicationModule(allowedDependencies = {"common", "user", "resource"})

  // user/package-info.java — needs core DTO for Player.user batch mapping, needs notification for DM check (if not fully decoupled in Step 6B)
  @ApplicationModule(allowedDependencies = {"common", "core :: controller.dto"})
  // If Step 6B.5 doesn't fully decouple user -> notification, add "notification" here

  // notification/package-info.java
  @ApplicationModule(allowedDependencies = {"common", "user", "core"})

  // statistic/package-info.java
  @ApplicationModule(allowedDependencies = {"common", "core", "user"})

  // resource/package-info.java — notification dependency eliminated by moving MediaChatMessage resolver
  @ApplicationModule(allowedDependencies = {"common", "user"})
  ```

- [ ] 10.2 Run `./gradlew test` -- `ModularityTests.verifyModularity` must pass with `allowedDependencies` in place.

- [ ] 10.3 Run full `./gradlew test` one final time. Run `./gradlew spotlessApply`. Done.
