# BlockedUserContext: Migrate from @RequestScope to GraphQLContext

## Problem

`BlockedUserContext` is annotated with `@RequestScope`, which stores the bean in servlet request attributes via `ThreadLocal`. Spring GraphQL with `spring.threads.virtual.enabled=true` dispatches `@QueryMapping`/`@SchemaMapping` handlers onto virtual threads. These virtual threads do not inherit the servlet request's `ThreadLocal`, causing `ScopeNotActiveException` whenever any code path accesses `BlockedUserContext`.

The `RequestAttributesThreadLocalAccessor` SPI approach was attempted but fails with `Cannot set request attribute - request is not active anymore!` because the servlet request completes before the virtual thread executes.

## Solution

Convert `BlockedUserContext` from a request-scoped Spring bean to a lazy-caching POJO. Create one instance per GraphQL request in `AuthenticationGraphQlInterceptor` and store it in `GraphQLContext`. Controllers access it via `@ContextValue`; services receive it as a method parameter.

## Design

### 1. `BlockedUserContext` becomes a lazy-caching POJO

- Remove `@Component` and `@RequestScope` annotations
- Remove `import org.springframework.web.context.annotation.RequestScope`
- Remove the `cachedPrincipalId` field and its `IllegalStateException` guard — no longer needed since `principalId` is bound at construction time
- Add `principalId` as a constructor parameter (bound at creation time in the interceptor)
- Constructor: `BlockedUserContext(String principalId, FriendshipRepository friendshipRepository)`
- `getBlockedUserIds()` — no longer takes `principalId` param; uses the instance field. Lazy-loads on first call, caches for subsequent calls (same behavior as today). Must be `synchronized` since multiple virtual threads within the same GraphQL request can call it concurrently (Java 25 no longer pins carrier threads on `synchronized`).
- `isBlocked(String userId)` — no longer takes `principalId` param. Delegates to `getBlockedUserIds().contains(userId)`.
- The `loadBlockedUserIds()` private method stays unchanged — paginated query via `FriendshipRepository`.

### 2. `AuthenticationGraphQlInterceptor` creates instances per request

- Inject `FriendshipRepository` into the interceptor constructor
- Add `private static final String BLOCKED_CONTEXT_KEY = "blockedUserContext"`
- The key constant `BLOCKED_CONTEXT_KEY = "blockedUserContext"` must match the `@ContextValue` parameter name in controllers (same convention as `PRINCIPAL_KEY = "principal"` matching `@ContextValue PlaygroundPrincipal principal`)
- In the `intercept` method, when a principal is found, create a `BlockedUserContext` and put it in `GraphQLContext`:
  ```java
  ctx.put(PRINCIPAL_KEY, principal);
  ctx.put(BLOCKED_CONTEXT_KEY, new BlockedUserContext(principal.id(), friendshipRepository));
  ```
- WebSocket requests: in the `instanceof WebSocketGraphQlRequest` branch, create the `BlockedUserContext` from the `PlaygroundPrincipal pp` already extracted in that branch (not from a second `SecurityUtil.getPrincipal()` call). A new `BlockedUserContext` is created per subscription event delivery (not per WebSocket session), which is correct — it ensures the blocked list reflects changes made mid-session.
- Unauthenticated requests: no `BlockedUserContext` created. Callers already guard with null/principal checks. Note: if `BlockedUserContext` construction throws, the interceptor must not swallow the exception — otherwise `@ContextValue(required = false)` silently returns null and the blocking filter is skipped.

### 3. Controller migration

Controllers that currently inject `BlockedUserContext` via constructor:
- **Remove** `BlockedUserContext` from constructor parameters and instance fields
- **Add** `@ContextValue(required = false) BlockedUserContext blockedUserContext` as a method parameter on handler methods that use it
- Method body calls stay the same but with updated signatures:
  - `blockedUserContext.isBlocked(userId)` (was `blockedUserContext.isBlocked(principalId, userId)`)
  - `blockedUserContext.getBlockedUserIds()` (was `blockedUserContext.getBlockedUserIds(principalId)`)
- Controllers that pass `BlockedUserContext` to service methods pass the `@ContextValue` parameter

Affected controllers (currently inject `BlockedUserContext` via constructor):
- `UserController` — both `user()` and `searchUsers()` handler methods need `@ContextValue`. `user()` calls `blockedUserContext.isBlocked()` directly; `searchUsers()` passes it to `playgroundUserService.searchUsers()`.
- `PlayerController`
- `GameParticipantController`
- `AbstractStatisticController` — protected helper `batchMapPlayer()` also needs a `BlockedUserContext` parameter, which cascades to all subclass `@BatchMapping` methods that call it
- `BasketballBoxScoreController` — passes `blockedUserContext` to `super.batchMapPlayer()` from its `@BatchMapping` methods

Affected controllers (do **not** currently inject `BlockedUserContext`, but call service methods that will gain a `blockedUserContext` parameter after the service migration in section 4):
- `GameController` — `games()` calls `gameService.getGames(...)` which uses `blockedUserContext`. Add `@ContextValue(required = false) BlockedUserContext blockedUserContext` to `games()` and pass it through.
- `NotificationController` — batch mapping for `game` field calls `gameService.getGames(...)`, and handler methods call `notificationService.getNotifications(...)`. Add `@ContextValue(required = false) BlockedUserContext blockedUserContext` to affected handler and `@BatchMapping` methods.
- `ChatMessageController` — calls `chatMessageService.getChatMessages(...)` which uses `blockedUserContext`. Add `@ContextValue(required = false) BlockedUserContext blockedUserContext` to affected handler methods.
- `ChatRoomController` — calls `chatRoomService.getChatRooms(...)` which uses `blockedUserContext`. Add `@ContextValue(required = false) BlockedUserContext blockedUserContext` to affected handler methods.
- `ResourceController` — calls `resourceService` methods that use `blockedUserContext`. Add `@ContextValue(required = false) BlockedUserContext blockedUserContext` to affected handler methods.

Note: `FeedController` calls `feedService.getFriendsActivityFeed()` which does not use `BlockedUserContext` — no changes needed. `ChatSubscriptionController` and `NotificationSubscriptionController` need verification: if their subscription handler methods call service methods that gain a `blockedUserContext` parameter, they also need `@ContextValue` added.

### 4. Service migration

Services that currently inject `BlockedUserContext` via constructor:
- **Remove** `BlockedUserContext` from constructor parameters and instance fields
- **Add** `BlockedUserContext blockedUserContext` parameter to service methods that use it
- Update method bodies for the new no-arg signatures (`getBlockedUserIds()`, `isBlocked(userId)`)

Affected services (implementations AND their interfaces):
- `GameService` / `GameServiceImpl`
- `LivestreamService` / `LivestreamServiceImpl`
- `ResourceService` / `ResourceServiceImpl`
- `ChatMessageService` / `ChatMessageServiceImpl`
- `ChatRoomService` / `ChatRoomServiceImpl`
- `AbstractStatisticService` (and subclass `BasketballBoxScoreServiceImpl`) — `getStatistics()` in the abstract class needs `blockedUserContext` as a parameter, which cascades to all subclass overrides
- `PlaygroundUserService` / `PlaygroundUserServiceImpl`
- `NotificationService` / `NotificationServiceImpl`

### 5. `SecurityUtil.buildPrincipalWithBlockedIds` signature change

- Change from: `buildPrincipalWithBlockedIds(PlaygroundPrincipal principal, BlockedUserContext blockedUserContext)`
- Change to: `buildPrincipalWithBlockedIds(PlaygroundPrincipal principal, Set<String> blockedUserIds)`
- Callers pass `blockedUserContext.getBlockedUserIds()` instead of the context object
- This decouples the utility method from the `BlockedUserContext` class

### 6. Test updates

- **Unit tests** (e.g., `PlayerControllerTest`, `AbstractStatisticControllerTest`) that construct controllers with `BlockedUserContext` as a constructor arg: remove it from the constructor call, pass `blockedUserContext` as a method parameter instead. `AbstractStatisticControllerTest` has a `TestStatisticController` inner class that passes `blockedUserContext` to `super()` — this must be updated to match the new controller design.
- **`@GraphQlTest` tests** (e.g., `PlayerControllerGraphQlTest`, `UserControllerGraphQlTest`, `GameParticipantControllerGraphQlTest`, `GameControllerGraphQlTest`, `BasketballBoxScoreControllerGraphQlTest`): `@MockitoBean BlockedUserContext` becomes non-functional since `BlockedUserContext` is no longer a Spring bean. Instead, register a test `WebGraphQlInterceptor` that creates a `BlockedUserContext` and puts it in `GraphQLContext`. Concrete pattern:
  ```java
  @TestConfiguration
  static class BlockedUserContextTestConfig {
      @Bean
      WebGraphQlInterceptor blockedUserContextInterceptor(FriendshipRepository friendshipRepository) {
          return (request, chain) -> {
              request.configureExecutionInput((input, builder) ->
                  builder.graphQLContext(ctx ->
                      ctx.put("blockedUserContext", new BlockedUserContext("test-user", friendshipRepository))
                  ).build());
              return chain.next(request);
          };
      }
  }
  ```
  Alternatively, if `AbstractGraphQlTest` already provides a `WebGraphQlTester`, add a shared helper method to `AbstractGraphQlTest` that populates the `BlockedUserContext` in the test context.
- **Service unit tests** that mock `BlockedUserContext`: replace with constructing a real instance or passing `Set.of()` / `Set.of("blocked-user")` directly. Affected test files:
  - `GameServiceImplTest`
  - `LivestreamServiceImplTest`
  - `ChatRoomServiceImplTest`
  - `ChatMessageServiceImplTest`
  - `NotificationServiceImplTest`
  - `BasketballBoxScoreServiceImplTest`
  - `ResourceServiceImplGameMediaTest`
- `BlockedUserContextTest`: update to use new constructor signature `(principalId, friendshipRepository)` and no-arg method signatures. **Delete** the `throwsWhenCalledWithDifferentPrincipalId` test — the behavior it tests (the `cachedPrincipalId` guard) is intentionally removed in this migration since `principalId` is now bound at construction time.
- `SecurityUtil` tests: update `buildPrincipalWithBlockedIds` calls to pass `Set<String>`

### 7. Cleanup

- Delete `src/main/resources/META-INF/services/io.micrometer.context.ThreadLocalAccessor` if it exists (SPI file from a previous fix attempt that doesn't solve the problem). This file may already have been deleted — verify before attempting removal.
- Delete `src/main/resources/META-INF/` directory if it exists and is empty after removal

## Why FriendshipRepository (not FriendshipService)

`BlockedUserContext` performs a low-level paginated data fetch for blocked friendships. `FriendshipService` is a higher-level service requiring `PlaygroundPrincipal`, `NotificationService`, and `PlaygroundUserService` — unnecessary dependencies for a simple query. Using the repository directly avoids circular dependencies and keeps the class focused.

## Risks

- **Large surface area**: ~8 service interfaces, ~8 service implementations, and ~10 controllers need signature changes. Mechanical but many files.
- **Abstract class cascading**: `AbstractStatisticController.batchMapPlayer()` and `AbstractStatisticService.getStatistics()` are inherited methods — adding `blockedUserContext` as a parameter cascades to all current and future subclass overrides. This is a source of merge conflicts.
- **Thread safety**: Multiple `@SchemaMapping`/`@BatchMapping` resolvers in the same GraphQL request can run concurrently on virtual threads, sharing the same `BlockedUserContext` instance. The lazy `getBlockedUserIds()` must be `synchronized`. Java 25 (JEP 491, delivered in Java 24) no longer pins carrier threads on `synchronized`, so this is safe.
- **WebSocket subscriptions**: Must verify that `BlockedUserContext` is also placed in `GraphQLContext` for WebSocket requests, not just HTTP.
- **Null safety**: Controllers using `@ContextValue(required = false)` must null-check `blockedUserContext` before calling methods (same pattern as existing `principal != null` guards). If `BlockedUserContext` construction fails in the interceptor and the exception is swallowed, the blocking filter is silently skipped.
- **Test migration**: `@MockBean BlockedUserContext` in `@GraphQlTest` tests becomes non-functional — must switch to injecting into `GraphQLContext`. Unit tests that construct controllers with `BlockedUserContext` in the constructor won't compile.
- **Spring Modulith boundary**: `AuthenticationGraphQlInterceptor` (in `configuration.graphql`) will depend on `FriendshipRepository` (in `user` module). The cross-module dependency already exists (`PlaygroundPrincipal`, `PlaygroundPrincipalJwtAuthenticationConverter`), so this adds to it rather than creating a new one. Verify modulith tests pass.
