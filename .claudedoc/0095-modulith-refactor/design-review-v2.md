# Modulith Refactoring Plan v2 — Review

## Overall Verdict
**NEEDS REVISION** — Two blocking issues with Spring Modulith API misunderstandings must be corrected before execution. Several factual inaccuracies in counts and field names should also be fixed to avoid confusion during implementation.

## Blocking Issues

### 1. `@Modulithic(sharedModules = "common")` does not exempt `common` from verification
The plan assumes `sharedModules` registers `common` as a shared kernel that bypasses `allowedDependencies` checks during `verify()`. This is **incorrect**. Per the Spring Modulith maintainer (spring-projects/spring-modulith#524), `sharedModules` only affects `@ApplicationModuleTest` bootstrap — it auto-includes those modules in test context scanning. It has **zero effect** on `verify()` or architectural enforcement.

**Fix required:** Replace this strategy with one of:
- (a) Every module explicitly lists `"common"` in its `allowedDependencies`
- (b) Do not use `allowedDependencies` at all and rely only on CLOSED module visibility + `@NamedInterface`
- (c) Make `common` an OPEN module (though this weakens encapsulation)

### 2. The `configuration` module cannot be excluded by omitting `@ApplicationModule`
Spring Modulith auto-detects **all direct sub-packages** of the main application package as modules (default detection strategy: `direct-subpackages`). The `configuration` package **will** be detected and verified regardless of whether it has `@ApplicationModule`.

**Fix required:** Either:
- (a) Use `ApplicationModules.of(Application.class, JavaClass.Predicates.resideInAPackage("com.wilton.playground.configuration.."))` to filter it during verification
- (b) Switch to `explicitly-annotated` detection strategy (but then ALL modules need `@ApplicationModule`)

## Significant Issues

### 3. `GameRole` leaks into `common/`
The plan classifies `GameRole` as a single-owner enum belonging only to `core/`, but it is also imported by `common/security/ResourceAttributeEnrichers.java`. Moving it to `core/domain/` would create a `common -> core` dependency, which violates the expected dependency direction. The plan must address this — either keep `GameRole` in the shared location, or refactor `ResourceAttributeEnrichers` to avoid the import.

### 4. `GameStatus` and `GameLifecycleEvent` are misclassified as cross-module
The plan states these are "used by core, statistic" and keeps them in `common/shared/` as cross-module enums. Verification found:
- `GameStatus`: used by `core/` and `common/` only — **zero** imports in `statistic/`
- `GameLifecycleEvent`: used by `core/` only (single file: `GameLifecycleServiceImpl.java`)

These should be reclassified. `GameLifecycleEvent` can move to `core/`. `GameStatus` needs to stay accessible to `common/` (or the `common/` usage needs refactoring).

### 5. Error record count is significantly off
The plan states "49 single-owner + 4 cross-module = 53" error records. Actual count is **36 single-owner + 4 cross-module = 40 total** (verified by glob of `common/controller/dto/error/`). This 25% overcount could lead to incorrect scoping of the migration effort.

## Minor Inaccuracies

### 6. PlaygroundPrincipal import count
Plan says 134 files import `PlaygroundPrincipal`. Actual count is **130 files** (157 total occurrences). Close but not exact.

### 7. Field name errors
- `GameMedia.uploadedBy` — actual field name is `addedBy` (`core/domain/GameMedia.java:48`)
- `ResourceMetadata.uploadedBy` — actual field name is `user` (`common/file/domain/ResourceMetadata.java:47`)

These matter if the plan references these fields during JPA relationship refactoring.

## Verified Correct

Both reviewers confirmed the following key claims:

- **PlaygroundPrincipal** is correctly located at `user/PlaygroundPrincipal.java` as a record in the `user/` base package
- **SecurityUtil and AuthenticationResult** do import PlaygroundPrincipal from `user/` (creating `common -> user` dependency)
- **PlaygroundPrincipalJwtAuthenticationConverter** imports from both `user/` module types
- **12 enums in `common/core/`** — exact count confirmed
- **SportType cross-module usage** — confirmed across `core/` (15+), `statistic/` (10), and `user/` (4 files)
- **PlaygroundUser.player bidirectional JPA relationship** — confirmed `@OneToOne(mappedBy = "playgroundUser")`
- **UserController imports 3 core types** — `PlayerGraphQLDto`, `Player`, `PlayerService` confirmed
- **user -> core imports are exactly 4** across 2 files — confirmed, no others
- **`@ApplicationModule(type = CLOSED/OPEN)` behavior** — correctly described in the plan
- **`@NamedInterface` on sub-packages** — valid approach, works at any depth
- **`allowedDependencies` syntax** — correct usage of module names and named interface references
- **`verify()` checks** — accurately described (illegal access, allowedDependencies, no cycles)
- **`ApplicationModules.of(...).verify()` API** — correct for verification tests
