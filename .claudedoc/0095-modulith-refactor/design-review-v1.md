# Spring Modulith Refactoring Plan -- Architect Review

## Sources Consulted

- [Spring Modulith Reference: Fundamentals](https://docs.spring.io/spring-modulith/reference/fundamentals.html)
- [Spring Modulith Discussion #82: Shared classes configuration](https://github.com/spring-projects/spring-modulith/discussions/82)
- [Spring Modulith Discussion #370: Common module dependency](https://github.com/spring-projects/spring-modulith/discussions/370)
- [Spring Modulith Discussion #478: Expose base package + sub-packages](https://github.com/spring-projects/spring-modulith/discussions/478)
- [Spring Modulith Discussion #493: Circular dependencies with events](https://github.com/spring-projects/spring-modulith/discussions/493)
- [Spring Modulith Discussion #495: Exposing types from internal packages](https://github.com/spring-projects/spring-modulith/discussions/495)
- [Spring Modulith Issue #284: Support for open application modules](https://github.com/spring-projects/spring-modulith/issues/284)
- [Spring Modulith Issue #524: Nested packages for sharedModules](https://github.com/spring-projects/spring-modulith/issues/524)
- [Breaking Dependency Cycles in Spring Modulith (plilja.se)](https://plilja.se/spring-modulith-and-breaking-dependency-cycles/)
- Spring Modulith 2.0.3 source documentation via context7

---

## Question 1: Is extracting `resource` as a new top-level module correct?

**Verdict: CORRECT -- but the plan understates the complexity.**

Extracting `common/file/` into a standalone `resource` module is the right call. It has its own controller, service, repository, domain, and even a Quartz job (`StaleResourceCleanupJob`). That is a module by any definition, not shared infrastructure.

**However, the plan misses a critical dependency issue.** The current `common/file/` code depends on:
- `core` module: `ResourceController` imports `GameMediaService`, `GameMediaRepository`, `GameMedia`, `ConfirmGameMediaUploadResponseGraphQLDto`
- `user` module: `ResourceServiceImpl` imports `PlaygroundUserRepository`, `PlaygroundPrincipal`, `BlockedUserContext`; `ResourceMetadata` has a JPA `@ManyToOne` to `PlaygroundUser`

The plan mentions the `ConfirmUploadResult` fix (removing the game media branch) but doesn't address:
1. The JPA relationship `ResourceMetadata -> PlaygroundUser`. This entity-level dependency means `resource` depends on `user`. This is fine directionally (resource -> user is acyclic), but the plan should call it out explicitly because it means `resource` cannot be fully independent -- it needs `user` as an `allowedDependency`.
2. After removing the game media branch, `resource` still depends on `user` for `PlaygroundPrincipal`, `BlockedUserContext`, and `PlaygroundUserRepository`.

**Recommendation:** The plan should document `resource`'s allowed dependencies explicitly: `resource -> common, user`. And the `ConfirmUploadResult` fix is a prerequisite, not a "nice to have bundled with Step 4."

---

## Question 2: Should enums like `SportType` move to `core/domain/`?

**Verdict: INCORRECT -- `SportType` and other cross-module enums should stay in `common`.**

The plan proposes moving all 12 enums from `common/core/` to `core/domain/` and exposing them via `@NamedInterface`. This is wrong for several reasons:

### The dependency direction problem

If `SportType` lives in `core/domain/`, then:
- `user` must declare `allowedDependencies = "core :: domain"` to use `SportType` in `UserPreferences`
- `statistic` must also declare `allowedDependencies = "core :: domain"`
- `notification` might need it transitionally

This creates a hub dependency where `core` becomes the center of a star topology. In Spring Modulith, the official recommendation from Oliver Drotbohm is to use a **shared module** (registered via `@Modulithic(sharedModules = ...)`) for cross-cutting types. From [Discussion #82](https://github.com/spring-projects/spring-modulith/discussions/82):

> "Most projects I know of simply declare a core module and register that as a shared module via the `@Modulithic` annotation."

### What Spring Modulith actually recommends

The DDD "Shared Kernel" pattern maps directly to Spring Modulith's `sharedModules` concept. Enums like `SportType`, `GameStatus`, and `GameLifecycleEvent` that are consumed by 3+ modules are shared kernel types. They belong in `common` (or a dedicated `shared` module) -- NOT in any feature module.

### Which enums to keep vs. move

The plan should split the 12 enums into two categories:

**Stay in `common` (used by multiple feature modules):**
- `SportType` -- used by `core`, `statistic`, `user`
- `GameStatus` -- used by `core`, `statistic`
- `GameLifecycleEvent` -- used by `core`, `statistic`

**Move to `core/domain/` (used only by `core`):**
- `GameRole`, `GameVisibility`, `StatEntryMode`, `ParticipationType`, `MediaSource`, `MediaType`, `LivestreamSource`, `UrlResolutionErrorCode`, `GameInvitationStatus`

This is the correct split: shared types stay shared, single-owner types go to their owner.

**Recommendation:** Keep `common/core/` as a sub-package of `common` for cross-module enums. Rename it to `common/shared/` or `common/domain/types/` to make its purpose clearer. Move single-module enums to `core/domain/`. Register `common` as a shared module via `@Modulithic`.

---

## Question 3: Error records ownership -- is per-module correct?

**Verdict: NEEDS REVISION -- the approach is correct in principle but has a technical complication the plan doesn't address.**

### Moving errors to owning modules is sound architecture

Each module owning its own errors is the right pattern. Error records like `GameNotFoundError` have no business living in `common`. The plan's ownership map is accurate.

### Cross-module error usage is the issue

The plan says cross-module errors (e.g., `UserNotFoundError` used by `core` and `notification`) should be "exposed via `@NamedInterface`." This works but creates a proliferation of named interfaces. You'd need:

- `user :: errors` named interface for `UserNotFoundError`, `UserBlockedError`
- `core :: errors` named interface for `GameNotFoundError`, `InvalidSportTypeError`

Each consuming module then needs `allowedDependencies` declarations. For example, `notification` would need `allowedDependencies = {"user :: errors", ...}`. This is workable but verbose.

### The `ResultUnionTypeResolverConfiguration` concern

The existing `ResultUnionTypeResolverConfiguration` resolves GraphQL union types by **class simple name**:

```java
String typeName = className.endsWith("GraphQLDto")
    ? className.substring(0, className.length() - "GraphQLDto".length())
    : className;
return env.getSchema().getObjectType(typeName);
```

This resolution is class-name-based, not package-based. Moving error records to different packages will NOT break this resolver -- it only cares about `getSimpleName()`. **The plan correctly identifies no issue here, but should state this explicitly to prevent confusion during implementation.**

### Alternative to consider

Instead of exposing error records via `@NamedInterface`, consider whether cross-module error records should stay in `common`. If `UserNotFoundError` is returned by controllers in `core`, `notification`, AND `user`, it's arguably a shared type. The counter-argument is that it's a user-domain concept and should live with user. Both are defensible; the plan should pick one and explain why.

**Recommendation:** Add a sentence confirming `ResultUnionTypeResolverConfiguration` is unaffected by package moves. For the 4 cross-module errors (`UserNotFoundError`, `UserBlockedError`, `GameNotFoundError`, `InvalidSportTypeError`), either (a) keep them in `common/controller/dto/error/` as the shared kernel approach, or (b) move them and expose via `@NamedInterface` with the `:: errors` convention. Option (b) is architecturally cleaner but requires more `allowedDependencies` wiring.

---

## Question 4: Is `@ApplicationModule(type = OPEN)` correct for `common`?

**Verdict: NEEDS REVISION -- use `@Modulithic(sharedModules = "common")` instead, and switch `common` to CLOSED with selective `@NamedInterface`.**

### What OPEN actually means

Per Spring Modulith docs and [Issue #284](https://github.com/spring-projects/spring-modulith/issues/284), OPEN modules:
1. Are excluded from cyclic dependency checks
2. Allow ALL internal types to be accessed by other modules
3. Were designed for **gradual legacy migration**, not for permanent shared modules

Using `OPEN` for `common` defeats the purpose of modulith enforcement. Any module can reach into any `common` sub-package without restriction. As the docs state: OPEN "hints at sub-optimal modularization in fully-modularized applications."

### What to do instead

**Step 1:** Add `@Modulithic(sharedModules = "common")` to `PlaygroundApplication.java`. This registers `common` as a shared module that is implicitly available to all other modules.

**Step 2:** Change `common` from OPEN to CLOSED:
```java
@ApplicationModule(type = ApplicationModule.Type.CLOSED)
package com.wilton.playground.common;
```

**Step 3:** Add `@NamedInterface` only to the packages that other modules actually need:
- `common/domain/` -- `AbstractAuditingEntity`, `Scrollable`, geo types
- `common/exception/` -- `ResourceNotFoundException`, `UnauthenticatedException`
- `common/security/` -- `SecurityUtil`, `PermissionService`, `AuthenticationResult`
- `common/api/` -- `GraphQLScrollUtil`, sort DTOs
- `common/repository/keyset/` -- keyset pagination
- `common/util/` -- utilities
- `common/core/` (or `common/shared/`) -- cross-module enums (if keeping them here per Q2)

Packages like `common/security/queryplan/` and `common/security/service/impl/` stay internal.

### Critical hidden dependency: `common -> user`

The plan completely misses that `common/security/` depends on `user`:
- `SecurityUtil` imports `PlaygroundPrincipal` and `BlockedUserContext`
- `AuthenticationResult` imports `PlaygroundPrincipal`
- `PlaygroundPrincipalJwtAuthenticationConverter` imports `PlaygroundPrincipal`, `PlaygroundUser`, and `PlaygroundUserService`

This means `common -> user` is a real dependency. If `common` is a shared module that every module depends on, and `common` itself depends on `user`, you effectively have circular transitive dependencies.

**This is the biggest issue in the entire plan and it is not addressed.** Solutions:
1. **Move `PlaygroundPrincipal` to `common/security/`**. It's a security record (JWT principal), not a user-domain entity. Every module in the application imports it. It belongs with the security infrastructure. This would break the `common -> user` dependency for the principal.
2. **Move `BlockedUserContext` to `common/security/`** or refactor the pattern to use a provider interface in `common` with the implementation in `user`.
3. **Move `PlaygroundPrincipalJwtAuthenticationConverter` to `configuration/`** since it's a Spring Security configuration bean, or to `user` since it depends on `PlaygroundUserService`.

**Recommendation:** `PlaygroundPrincipal` MUST move to `common` (it's imported by 134 files across all modules -- it is the most cross-cutting type in the application). `BlockedUserContext` should have an interface in `common/security/` with the implementation staying in `user`. `PlaygroundPrincipalJwtAuthenticationConverter` should move to `configuration/` since it wires Spring Security beans.

---

## Question 5: Breaking `core <-> user` cycle -- is Spring events the right pattern?

**Verdict: NEEDS REVISION -- the cycle analysis is incomplete and the proposed direction is underspecified.**

### Analyzing the actual cycle

**`user -> core` direction (4 imports, in 2 files):**
- `PlaygroundUser.java` has `@OneToOne(mappedBy = "playgroundUser") Player player` -- JPA entity relationship
- `UserController.java` imports `PlayerGraphQLDto`, `Player`, `PlayerService` -- to resolve the `user.player` GraphQL field

**`core -> user` direction (50+ imports, in 20+ files):**
- Entity-level: `GameMedia`, `GameMember`, `GameInvitation` have `@ManyToOne PlaygroundUser` relationships
- Service-level: Many `core` services import `PlaygroundPrincipal`, `BlockedUserContext`, `PlaygroundUserRepository`, `PlaygroundUserService`, `FollowService`
- Controller-level: Several `core` controllers import `UserGraphQLDto`, `PlaygroundUser`

### The asymmetry reveals the answer

The `core -> user` direction is massive and structural (entity relationships, service dependencies). The `user -> core` direction is tiny and limited to one GraphQL field resolution. This makes the direction obvious:

**`user` should depend on `core` is wrong.** `core` is the game module; `user` is the user module. Users exist independently of games. The natural direction is `core -> user` (games reference users), not the other way around.

### How to break it

The `user -> core` references are:
1. `PlaygroundUser.player` JPA relationship -- remove the bidirectional mapping. `Player` already has a reference to `PlaygroundUser`. The reverse mapping is only used in `UserController` to resolve `user { player { ... } }`. Instead, `UserController` can query `PlayerService` by userId without `PlaygroundUser` needing the field.
2. `UserController` importing core types -- use `@SchemaMapping` in `core`'s `PlayerController` instead. Add a `@SchemaMapping(typeName = "User") Player player(UserGraphQLDto user)` method in `core`. This way `core` resolves the `player` field on `User`, not `user` module.

This eliminates all `user -> core` imports without events. Events are overkill for this case.

### Events are NOT the right pattern here

Spring events (via `ApplicationEventPublisher` / `@ApplicationModuleListener`) are designed for **fire-and-forget side effects** (e.g., "order completed, update inventory"). They are NOT suitable for:
- JPA entity relationships (you can't event your way out of a `@ManyToOne`)
- Synchronous data resolution (GraphQL field resolvers need to return data, not fire events)

The plan's suggestion of "core publishes events that user listens to" misidentifies the direction and the mechanism.

**Recommendation:** Break the cycle by:
1. Removing `PlaygroundUser.player` bidirectional mapping
2. Moving the `user.player` GraphQL field resolution to `core` module's `PlayerController` (add `@SchemaMapping(typeName = "User")`)
3. Establishing the allowed dependency direction: `core -> user` (one-way)
4. Do NOT use events for this cycle -- it's a data dependency, not a side effect

### Where events ARE appropriate

The plan should mention that the existing event pattern (`UserCreatedApplicationEvent` published by `user`, consumed by `core`'s `PlayerAutoCreationListener`) is the correct use of events. The cycle-breaking doesn't need new events -- it needs removing the reverse JPA mapping and relocating a GraphQL field resolver.

---

## Question 6: `ModularityTests` approach -- what should the test verify?

**Verdict: NEEDS REVISION -- the test strategy is underspecified.**

### What `verify()` actually checks

`ApplicationModules.of(PlaygroundApplication.class).verify()` checks three things:
1. No module dependency cycles
2. No access to internal packages from other modules
3. All `allowedDependencies` declarations are respected

### The migration problem

If you add `verify()` in Step 1, it will immediately fail on:
- The `core <-> user` cycle
- 19 `@NamedInterface` packages that expose everything (won't fail per se, but internal access checks won't catch anything meaningful)
- `common` importing from `core` and `user`

The plan says "the test will fail, which is expected. Use `@ApplicationModule(allowedDependencies = ...)` to document the current state before tightening." This is the right intent but the wrong mechanism. `allowedDependencies` restricts a module's OWN dependencies -- it can't whitelist cycle violations.

### Recommended approach

**Step 1a:** Add `ModularityTests` but start with `ApplicationModules.of(PlaygroundApplication.class)` (without `.verify()`) to print the module structure and inspect it. This is diagnostic, not enforcing.

**Step 1b:** After all structural moves (Steps 2-6), THEN add `.verify()`. Before that, it will only produce noise.

**Step 1c:** If you want incremental enforcement, Spring Modulith supports per-module integration tests via `@ApplicationModuleTest`. You can test individual modules in isolation while the global `verify()` is still failing.

**Recommendation:** Move `ModularityTests` with `verify()` to the LAST step (after Step 8), not the first. In Step 1, add a diagnostic test that prints the module structure without verifying:

```java
@Test
void printModuleStructure() {
    ApplicationModules modules = ApplicationModules.of(PlaygroundApplication.class);
    modules.forEach(System.out::println);
}
```

---

## Question 7: The `controller/dto/error/` subpackages -- do they need their own `@NamedInterface`?

**Verdict: NEEDS REVISION -- the plan conflates two different concerns.**

### How Spring Modulith handles nested packages

In a CLOSED module, ONLY the base package (e.g., `com.wilton.playground.core`) is the API package. ALL sub-packages are internal by default. This means:

- `core/controller/` -- internal
- `core/controller/dto/` -- internal
- `core/controller/dto/error/` -- internal
- `core/domain/` -- internal (unless `@NamedInterface` is added)
- `core/service/` -- internal

To expose `core/controller/dto/error/` to other modules, you MUST add `@NamedInterface("errors")` to that package. You'd also need `@NamedInterface` on `core/domain/` for the enums.

### The proliferation problem

The plan proposes `controller/dto/error/` subpackages in each module. For the 4 cross-module error cases, this means:
- `core/controller/dto/error/package-info.java` with `@NamedInterface("errors")`
- `user/controller/dto/error/package-info.java` with `@NamedInterface("errors")`
- Consuming modules need `allowedDependencies = {"user :: errors", "core :: errors"}`

This is technically correct but fights against the Spring Modulith maintainer's recommendation. From [Discussion #495](https://github.com/spring-projects/spring-modulith/discussions/495), Oliver Drotbohm recommends keeping public types in the **base package** (the module root) rather than creating deep nested packages with `@NamedInterface`.

### Better approach for cross-module types

For types that MUST be exposed to other modules (like cross-module error records), consider:
1. Place them in the **module's base package** (e.g., `com.wilton.playground.core.UserNotFoundError`), not in nested `controller/dto/error/`
2. Or use a single named interface per module (e.g., `core/api/` with `@NamedInterface("api")`) containing all externally-visible types

For types that are module-internal (the vast majority of the 53 error records), they can live anywhere in the module's sub-packages without `@NamedInterface`.

**Recommendation:** For each module, put cross-module error records in either the base package or a single `api/` named interface package. Keep module-internal errors in `controller/dto/error/` without `@NamedInterface`. This minimizes named interface proliferation while maintaining clean internal organization.

---

## Question 8: Sequencing -- is the order correct?

**Verdict: INCORRECT -- several dependencies between steps are missed, and a critical Step 0 is needed.**

### Missing Step 0: Fix `PlaygroundPrincipal` location

Before ANY module work, `PlaygroundPrincipal` must move from `user` to `common/security/`. It is imported by 134 files across every module. If it stays in `user`, then `common/security/` (which uses it) creates a `common -> user` cycle, and every other module has an implicit dependency on `user`. This is the single most impactful structural change and should happen first.

Similarly, `PlaygroundPrincipalJwtAuthenticationConverter` should move to `configuration/` in this step.

### Step 1 should NOT include `verify()`

As discussed in Q6, adding `verify()` at the start will fail on the cycle. The diagnostic test should come first; `verify()` should come last.

### Steps 2 and 3 have a hidden dependency on `@Modulithic`

If enums move to `core/domain/` and other modules need to import them, those modules need `allowedDependencies` wired. But if you follow Q2's recommendation (keep cross-module enums in `common` and register `common` as `sharedModules`), then `@Modulithic` must be configured before Step 2.

### Step 4 depends on Step 7 analysis

Extracting `resource` requires understanding the dependency graph. The plan says to do the `ConfirmUploadResult` fix in Step 4, but the `common -> core` dependency in `ResourceController` is the same class of problem as the cycle. It should be analyzed together.

### Revised sequencing

1. **Step 0**: Move `PlaygroundPrincipal` to `common/security/`. Move `PlaygroundPrincipalJwtAuthenticationConverter` to `configuration/`. Move `BlockedUserContext` interface to `common/security/`, keep implementation in `user`. This breaks `common -> user` dependency.
2. **Step 1**: Add `@Modulithic(sharedModules = "common")` to `PlaygroundApplication`. Change `common` to CLOSED. Add selective `@NamedInterface` to `common` packages. Add diagnostic `ModularityTests` (without `verify()`).
3. **Step 2**: Add `@ApplicationModule` to `core`, `user`, `notification`, `statistic`. Strip the 19 existing `@NamedInterface` annotations down to only what's needed.
4. **Step 3**: Move single-module enums from `common/core/` to `core/domain/`. Keep cross-module enums (`SportType`, `GameStatus`, `GameLifecycleEvent`) in `common`. Move `common/notification/` types to `notification/domain/`.
5. **Step 4**: Move error records to owning modules.
6. **Step 5**: Move domain exceptions to owning modules.
7. **Step 6**: Break `core <-> user` cycle (remove bidirectional JPA mapping, move GraphQL resolver).
8. **Step 7**: Extract `resource` module from `common/file/` (with `ConfirmUploadResult` fix).
9. **Step 8**: Tighten `@NamedInterface` exposure.
10. **Step 9**: Enable `verify()` in `ModularityTests`. This is the victory lap.

---

## Additional Issues Found

### Issue A: `common/security/` depends on `user` (NOT addressed in plan)

This is the elephant in the room. `SecurityUtil`, `AuthenticationResult`, and `PlaygroundPrincipalJwtAuthenticationConverter` all import from `user`. If `common` is supposed to be the shared kernel that everything depends on, it CANNOT depend on a feature module. The plan talks about `common -> core` (the `ResourceController` problem) but completely ignores `common -> user`.

Files affected:
- `SecurityUtil.java`: imports `PlaygroundPrincipal`, `BlockedUserContext`
- `AuthenticationResult.java`: imports `PlaygroundPrincipal`
- `PlaygroundPrincipalJwtAuthenticationConverter.java`: imports `PlaygroundPrincipal`, `PlaygroundUser`, `PlaygroundUserService`

### Issue B: `PlaygroundPrincipal` is in the wrong module

`PlaygroundPrincipal` is a record containing JWT claims (id, username, email, authorities). It is NOT a user-domain concept -- it's a security/authentication concept. It lives in `user` base package but is imported by 134 files across every module. This is the most heavily cross-referenced type in the entire application.

It should live in `common/security/` alongside `SecurityUtil` and the JWT converter. This is not just a convenience move -- it's architecturally necessary to break the `common -> user` dependency.

### Issue C: Entity-level cross-module JPA relationships are not addressed

The plan focuses on import-level dependencies but doesn't address JPA entity relationships:
- `GameMedia.uploadedBy` -> `PlaygroundUser` (core -> user at entity level)
- `GameMember.playgroundUser` -> `PlaygroundUser` (core -> user)
- `GameInvitation.invitee` / `inviter` -> `PlaygroundUser` (core -> user)
- `PlaygroundUser.player` -> `Player` (user -> core, bidirectional)
- `ResourceMetadata.uploadedBy` -> `PlaygroundUser` (resource -> user)

Spring Modulith considers these dependencies. `verify()` will flag them. The plan needs to acknowledge that `core -> user` at the entity level is intentional and will be an allowed dependency, while `user -> core` (`PlaygroundUser.player`) must be removed.

### Issue D: `configuration` module is never mentioned

The `configuration` package contains `ResultUnionTypeResolverConfiguration` and other Spring config beans. The plan doesn't discuss whether it needs `@ApplicationModule` or how its dependencies are handled. It imports error types from `common` (which will move) and likely depends on types from every module. It should probably be excluded from module verification (it's infrastructure config, not a business module) or treated as another shared module.

---

## Overall Assessment

**The plan needs significant revision before execution.** The core ideas are sound (move domain types to owning modules, extract resource, break the cycle, add verification), but:

1. **The `common -> user` dependency via `PlaygroundPrincipal` is the most critical issue and is not addressed at all.** This must be solved first -- it affects every subsequent step.

2. **`@ApplicationModule(type = OPEN)` for `common` is wrong.** Use `@Modulithic(sharedModules = "common")` with CLOSED + selective `@NamedInterface`.

3. **Moving ALL enums to `core` is wrong.** Cross-module enums (`SportType`, `GameStatus`, `GameLifecycleEvent`) are shared kernel types and should stay in `common`.

4. **The cycle-breaking strategy is underspecified and uses the wrong mechanism.** The cycle is easily broken by removing one bidirectional JPA mapping and relocating a GraphQL field resolver -- no events needed.

5. **The sequencing puts `verify()` too early.** It should be the last step, not the first.

6. **Entity-level JPA cross-module relationships need explicit acknowledgment** as allowed dependencies.

The plan is a solid draft that correctly identifies the problems. With the revisions above, it will be ready to execute.
