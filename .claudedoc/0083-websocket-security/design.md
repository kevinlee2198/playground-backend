# WebSocket Authentication Security Design

## Problem

The `AuthenticationGraphQlInterceptor` validates a JWT once at `connection_init`, caches the `PlaygroundPrincipal` in session attributes, and reuses it for the lifetime of the connection. There is no token expiry enforcement, no session registry for forced disconnect, no keep-alive configuration, and no Origin header validation.

This puts the project at parity with raw graphql-ws defaults but behind Hasura, Supabase, and Directus on security posture.

## Scope

**Tier 1 (critical security):**
- Server-side JWT `exp` enforcement — close connections when tokens expire
- Session registry for forced disconnect — close all connections for a user on demand

**Tier 2 (defense-in-depth):**
- WebSocket keep-alive and connection-init-timeout configuration
- Origin header validation during WebSocket handshake

**Out of scope:**
- Client-side preemptive reconnect (frontend concern)
- Resource-level permission re-checks on active subscriptions (Tier 3)
- Periodic token introspection (Tier 3)
- Connection rate limiting (Tier 3)

## Constraints

- `WebSocketSessionInfo` does not expose `WebSocketSession.close()` — confirmed gap in Spring GraphQL, no open issues to add it.
- `WebSocketTransportRegistration.addDecoratorFactory()` is STOMP-only — does not apply to Spring GraphQL's WebSocket pipeline.
- `WebSocketConfigurer` is completely separate from Spring GraphQL's auto-configured `WebSocketHandlerMapping`.
- Only one `WebSocketGraphQlInterceptor` is allowed per chain.
- `WebSocketSessionInfo.getId()` and `WebSocketSession.getId()` return the same value (confirmed from Spring GraphQL source).
- The auto-configured `graphQlWebSocketMapping` bean injects `GraphQlWebSocketHandler` by concrete type and has no `@ConditionalOnMissingBean` — it cannot be overridden. A `BeanPostProcessor` that replaces the handler bean with a `WebSocketHandlerDecorator` would cause a `BeanNotOfRequiredTypeException` at startup.
- The `graphQlWebSocketHandler` bean DOES have `@ConditionalOnMissingBean` — providing a custom bean of the same type suppresses the auto-configured one. The mapping bean then injects the custom bean transparently because it IS a `GraphQlWebSocketHandler` (by subclass).
- `GraphQlWebSocketHandler` is not `final`. Its `afterConnectionEstablished` and `afterConnectionClosed` methods (inherited from `TextWebSocketHandler`) are not `final` and can be overridden.

## Architecture

### New Components

**`WebSocketSessionRegistry`** (`configuration.graphql` package)

In-memory registry mapping sessions to users. Three maps:
- `ConcurrentHashMap<String, WebSocketSession>` — sessionId to raw session (for closing)
- `ConcurrentHashMap<String, Set<String>>` — userId to set of sessionIds (for forced disconnect)
- `ConcurrentHashMap<String, String>` — sessionId to userId (reverse lookup for cleanup)

Public API:
- `registerSession(String sessionId, WebSocketSession session)` — called by handler subclass on connection open
- `associateUser(String sessionId, String userId)` — called by interceptor after JWT decode
- `deregisterSession(String sessionId)` — called by handler subclass on connection close; removes session from all three maps atomically
- `closeSession(String sessionId, CloseStatus status)` — close a single session
- `closeAllForUser(String userId, CloseStatus status)` — close all sessions for a user

The `deregisterSession` method must use `ConcurrentHashMap.compute()` for the userId-to-sessionIds map to atomically remove the sessionId and clean up empty entries. A naive `set.remove(id); if (set.isEmpty()) map.remove(key, emptySet)` has a race condition where a concurrent `associateUser` can add a session to the set between the `isEmpty()` check and the `remove` call, permanently orphaning that session.

The in-memory approach is correct because `WebSocketSession` objects are inherently JVM-local. If the application scales to multiple instances, a pub/sub broadcast layer (e.g., Redis Pub/Sub) would be added on top — the local registry stays, each node listens for cross-node disconnect commands.

**`SessionTrackingGraphQlWebSocketHandler`** (`configuration.graphql` package)

Extends `GraphQlWebSocketHandler`. Overrides `afterConnectionEstablished` and `afterConnectionClosed` to register/deregister raw `WebSocketSession` references in the `WebSocketSessionRegistry`.

```java
public class SessionTrackingGraphQlWebSocketHandler extends GraphQlWebSocketHandler {

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        registry.registerSession(session.getId(), session);
        super.afterConnectionEstablished(session);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        registry.deregisterSession(session.getId());
        super.afterConnectionClosed(session, status);
    }
}
```

This replaces the originally proposed `WebSocketSessionTrackingDecorator` + `WebSocketHandlerBeanPostProcessor` approach, which fails because `graphQlWebSocketMapping` injects `GraphQlWebSocketHandler` by concrete type. By subclassing instead of decorating, the handler IS a `GraphQlWebSocketHandler` and the auto-configured mapping bean accepts it transparently.

The handler subclass is provided as a `@Bean` in `GraphQlWebSocketConfiguration`. Since the auto-configured `graphQlWebSocketHandler` bean has `@ConditionalOnMissingBean`, our bean takes precedence.

**`GraphQlWebSocketConfiguration`** (`configuration.graphql` package)

`@Configuration` class that provides the custom `graphQlWebSocketHandler` bean. Replicates the auto-configuration's JSON converter logic (`HttpMessageConverters.forServer().registerDefaults().build()`, find first converter that can read `Map.class` as `APPLICATION_JSON`) and passes it along with `WebGraphQlHandler`, `connectionInitTimeout`, and `keepAlive` from `GraphQlProperties` to the `SessionTrackingGraphQlWebSocketHandler` constructor.

**`WebSocketExpiryScheduler`** (`configuration.graphql` package)

Schedules delayed session closes at JWT `exp` time using a dedicated `SimpleAsyncTaskScheduler` (Spring 6.1+, virtual thread support).

- `scheduleExpiry(String sessionId, Instant expiry)` — schedules `registry.closeSession(sessionId, CloseStatus(4403))` at the given instant. Stores the `ScheduledFuture` keyed by sessionId for cancellation. The scheduled runnable removes its own entry from the futures map after execution (self-cleaning), so map entries do not leak if `cancelExpiry` is never called. If called for a sessionId that already has a pending future, the existing future is cancelled before scheduling the new one.
- `cancelExpiry(String sessionId)` — cancels the scheduled future if the client disconnects before expiry.

The scheduler must use `ConcurrentHashMap.compute()` for the futures map to make the cancel-and-replace operation atomic. A naive `futures.remove(); futures.put()` has a race where a concurrent `cancelExpiry` between the two calls would find no entry and return without cancelling.

The `TaskScheduler` bean must be named something specific (e.g., `"webSocketExpiryTaskScheduler"`) and injected via `@Qualifier` to avoid conflicting with Spring Boot's auto-configured `TaskScheduler` bean name (`"taskScheduler"`), which would suppress `TaskSchedulingAutoConfiguration` and break any `@Scheduled` methods.

`SimpleAsyncTaskScheduler` is the right choice: Spring-managed lifecycle, virtual thread support (already enabled in this project), `schedule(Runnable, Instant)` directly maps to the use case, and the returned `ScheduledFuture` makes cancellation trivial.

### Modified Components

**`AuthenticationGraphQlInterceptor`** (existing)

Changes to `handleConnectionInitialization`:
1. After decoding the JWT and extracting `PlaygroundPrincipal`, also extract the `exp` claim.
2. Call `registry.associateUser(sessionId, principal.id())` to establish the userId-to-session mapping.
3. Call `expiryScheduler.scheduleExpiry(sessionId, expInstant)` to schedule the close (only if `exp` is non-null).

Currently `SecurityUtil.extractPrincipalFromToken` returns `Optional<PlaygroundPrincipal>`, discarding the JWT. Change the return type to a record like `AuthenticationResult(PlaygroundPrincipal principal, Instant tokenExpiry)` wrapped in `Optional`. The `Jwt.getExpiresAt()` method provides the `exp` claim as an `Instant` directly (returns `@Nullable Instant`). This keeps the extraction logic in `SecurityUtil` and avoids decoding the JWT twice.

New `handleConnectionClosed` override:
1. Call `expiryScheduler.cancelExpiry(sessionId)` — prevents the timer from firing after a normal disconnect.

Note: `handleConnectionClosed` only fires if `connection_init` was received, which is exactly the condition under which we'd have scheduled an expiry. The interceptor does NOT need to call `registry.deregisterSession()` — the handler subclass already handles that in `afterConnectionClosed`, which fires before `handleConnectionClosed`. Calling it again would be a harmless no-op (idempotent), but it's unnecessary and architecturally misleading.

### Configuration Changes

**`application.yaml`** — add keep-alive and connection-init-timeout:
```yaml
spring:
  graphql:
    websocket:
      keep-alive: 30s
      connection-init-timeout: 60s
```

- `keep-alive: 30s` — sends graphql-ws `Ping` messages every 30 seconds. Detects dead connections and prevents intermediary proxies/load balancers from closing idle connections.
- `connection-init-timeout: 60s` — closes connections that never send `connection_init` within 60 seconds. Prevents resource exhaustion from connections that open the WebSocket but never initialize.

**Origin header validation** — deferred to a follow-up. The bearer token pattern already mitigates Cross-Site WebSocket Hijacking. The approach needs its own design decision (HandshakeInterceptor with configurable allowlist, profile-specific overrides). OWASP recommends it as defense-in-depth.

## Data Flow

### JWT Expiry Enforcement

```
1. Client connects via WebSocket
2. SessionTrackingGraphQlWebSocketHandler.afterConnectionEstablished()
   → Registry stores: sessionId → WebSocketSession
3. super.afterConnectionEstablished() runs GraphQlWebSocketHandler logic
4. Client sends connection_init with JWT
5. Interceptor.handleConnectionInitialization()
   → Decode JWT → extract PlaygroundPrincipal + exp claim
   → Registry: associate userId → sessionId
   → ExpiryScheduler: schedule close at exp instant
6. [Time passes... token expires]
7. ExpiryScheduler fires
   → Registry.closeSession(sessionId, CloseStatus(4403, "Forbidden"))
8. Client detects 4403, refreshes token via Keycloak, reconnects
```

### Forced Disconnect

```
1. Some action triggers disconnect (Spring Event, admin action, etc.)
2. Registry.closeAllForUser(userId, CloseStatus(4403, "Forbidden"))
   → Look up all sessionIds for userId
   → Close each WebSocketSession with 4403
3. Clients detect 4403, attempt reconnect
   → If account disabled: new JWT fails, client shows error
   → If password changed: old refresh token may be revoked
```

### Cleanup (normal close)

```
1. WebSocket closes (from either side)
2. SessionTrackingGraphQlWebSocketHandler.afterConnectionClosed()
   → Registry.deregisterSession(): removes session from all three maps atomically
3. super.afterConnectionClosed() runs GraphQlWebSocketHandler logic
   → Calls interceptor.handleConnectionClosed()
4. Interceptor.handleConnectionClosed()
   → ExpiryScheduler cancels scheduled future
```

The cleanup ordering is well-defined: the handler subclass deregisters the session first (removing the raw `WebSocketSession` reference, the userId mapping, and the reverse lookup), then `super.afterConnectionClosed()` runs `GraphQlWebSocketHandler`'s cleanup logic which calls `interceptor.handleConnectionClosed()`, where the expiry timer is cancelled. This means by the time the interceptor's `handleConnectionClosed` fires, the session is already gone from the registry — `cancelExpiry` is the only meaningful operation left.

### Unauthenticated Connections

No change from current behavior. If no token is provided in `connection_init`, no principal is stored, no expiry is scheduled, and the connection stays open for public subscriptions.

**Residual risk:** Authenticated connections are bounded by JWT `exp`. Unauthenticated connections that send `connection_init` without a token have unbounded lifetime. This is acceptable for now — public subscriptions (e.g., live game scores) need long-lived anonymous connections. Connection rate limiting (Tier 3) would address resource exhaustion from malicious anonymous connections.

## Close Code: 4403 (Forbidden)

Per the graphql-ws protocol, close code 4403 is explicitly **not fatal** — clients will automatically retry the connection. This is the correct code for token expiry because:

- graphql-ws JS client (used by Apollo Client, urql, Relay): auto-retries with randomized exponential backoff, re-invokes `connectionParams` (where the client refreshes the token)
- **Apollo Kotlin**: does NOT auto-retry by default — requires explicit `webSocketReopenWhen` configuration. This must be documented for the mobile team.

## Security Considerations

- **Race condition on close**: The `ScheduledFuture` fires on a virtual thread. By the time it executes, the session may already be closed. `closeSession` must check `session.isOpen()` before calling `close()`.
- **Cleanup ordering**: The handler subclass's `afterConnectionClosed` runs before `GraphQlWebSocketHandler`'s internal cleanup (which calls `interceptor.handleConnectionClosed`). This means the registry is fully cleaned up before the interceptor fires. The interceptor only needs to cancel the expiry timer — it should NOT attempt to read the userId mapping (it's already gone). This single-phase cleanup (handler does all registry work, interceptor does all scheduler work) is simpler and safer than the two-phase approach.
- **Memory leaks**: If `handleConnectionClosed` fails to fire (documented in spring-graphql#872, fixed in 1.2.6), the handler subclass's `afterConnectionClosed` still runs and fully cleans the registry. The `ScheduledFuture` would remain in the futures map, but the scheduled runnable is self-cleaning (removes its own entry after execution), so it fires, hits a no-op `closeSession` (session already gone), and cleans itself up. No leak.
- **Concurrent closes**: `closeSession` and `closeAllForUser` may race. Both check `session.isOpen()` — the loser is a no-op. `WebSocketSession.close()` is safe to call on an already-closed session in Spring's implementation (it just logs and returns).
- **Atomic registry operations**: `deregisterSession` must use `ConcurrentHashMap.compute()` for the userId-to-sessionIds map to atomically remove the sessionId and clean up empty entries. `scheduleExpiry` must use `ConcurrentHashMap.compute()` for the futures map to atomically cancel-and-replace. See the Architecture section for details on both race conditions.
- **Clock skew**: The expiry is scheduled at the `exp` instant from the decoded `Jwt` (via `Jwt.getExpiresAt()`). The `JwtDecoder` has its own clock skew tolerance (Spring Security defaults to 60 seconds) which governs whether the token is accepted at decode time. The scheduled close fires at the nominal `exp` — this is intentional. The token was valid when accepted; the close fires when it nominally expires.
- **Null expiry**: `Jwt.getExpiresAt()` returns `@Nullable Instant`. If the JWT has no `exp` claim, the `AuthenticationResult.tokenExpiry()` is null and no expiry is scheduled. The connection stays open until closed by other means.
- **Close reason string**: The close reason must be kept short (RFC 6455 allows max 123 bytes) and must not contain sensitive information (user IDs, token details). Use a fixed string like `"Forbidden"`.
- **Logging**: `closeAllForUser` should log the userId and the number of sessions closed at WARN level for audit trail purposes.

## Testing Strategy

**Unit tests:**
- `WebSocketSessionRegistry`: register/deregister, closeSession on open/closed session, closeSession with IOException (swallowed), closeAllForUser with multiple sessions (including mixed open/closed), closeAllForUser continues after IOException on one session, associateUser for unregistered sessionId, deregisterSession removes userId mapping atomically, deregisterSession of last session for user fully cleans up
- `WebSocketExpiryScheduler`: schedule and verify firing, cancel before firing, schedule with already-past expiry (fires immediately), schedule replaces existing future for same sessionId, self-cleaning after firing (cancelExpiry is no-op)
- `SessionTrackingGraphQlWebSocketHandler`: afterConnectionEstablished registers session and delegates to super, afterConnectionClosed deregisters session and delegates to super
- `AuthenticationGraphQlInterceptor`: verify expiry scheduling on authenticated connection, verify no scheduling on unauthenticated connection, verify no scheduling when JWT has null expiry, verify cleanup (cancelExpiry) on close, verify unauthenticated close is a no-op

**Integration tests:**
- Connect with a short-lived JWT, verify connection closes with 4403 after expiry
- Connect without a token, verify connection stays open
- Connect, then call `closeAllForUser`, verify connection closes with 4403
- Verify keep-alive pings are sent at the configured interval

## References

- [Research document](.claudedoc/websocket-auth-security-review/research.md) — full security review with industry comparison, protocol analysis, and OWASP recommendations
- [graphql-ws token expiry recipe](https://the-guild.dev/graphql/ws/recipes) — canonical server/client pattern
- [Spring GraphQL transports reference](https://docs.spring.io/spring-graphql/reference/transports.html)
- [spring-graphql#268](https://github.com/spring-projects/spring-graphql/issues/268) — connection_init auth (resolved, no close API added)
- [spring-graphql#276](https://github.com/spring-projects/spring-graphql/issues/276) — improve server handling of WebSocket connection closing
- [spring-graphql#872](https://github.com/spring-projects/spring-graphql/issues/872) — handleConnectionClosed not called for idle connection timeouts
- [OWASP WebSocket Security Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/WebSocket_Security_Cheat_Sheet.html)
- Spring Boot 4.0.4 auto-config: `GraphQlWebMvcAutoConfiguration$WebSocketConfiguration` — `graphQlWebSocketHandler` has `@ConditionalOnMissingBean`, `graphQlWebSocketMapping` does not
