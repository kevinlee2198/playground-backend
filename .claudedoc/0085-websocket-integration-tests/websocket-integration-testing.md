# WebSocket Integration Testing Proposal

## Problem

Integration tests (`AbstractIntegrationTest`) only support HTTP via `HttpGraphQlTester`. There is no way to test subscriptions, WebSocket authentication (`connection_init` JWT flow), session tracking, or JWT expiry enforcement end-to-end. The subscription controller tests (`@GraphQlTest`) execute against the in-memory `ExecutionGraphQlService` — they never open a real WebSocket connection.

## Goal

Add `WebSocketGraphQlTester` support to `AbstractIntegrationTest` so that integration tests can:

1. Open real WebSocket connections to the running server
2. Authenticate via `connection_init` payload (same path as production clients)
3. Subscribe and receive events over WebSocket transport
4. Verify the full pipeline: `connection_init` → JWT decode → session registry → subscription → event delivery → cleanup

## Constraints

- **No `@AutoConfigureWebSocketGraphQlTester`** — Spring Boot does not provide one. Must be built manually.
- **One `WebSocketGraphQlTester` = one WebSocket connection = one user.** The `connection_init` payload is sent once per connection; different users need separate instances.
- **WebSocket connections must be explicitly closed** — unlike HTTP testers, WebSocket connections stay open until `stop()` is called. Leaked connections cause test pollution and port exhaustion.
- **`ReactorNettyWebSocketClient` works against Spring MVC servers** — the client is Reactor-based but connects over standard WebSocket protocol. No WebFlux server required.
- **Subscription timing** — the subscription must be active before the event fires. Tests must use `StepVerifier.verifyLater()` + trigger + `verify(Duration)` to avoid race conditions.
- **Shared `JwtDecoder` mock** — the same mocked `JwtDecoder` serves both HTTP and WebSocket authentication. The `authenticatedTester()` helper already stubs `jwtDecoder.decode(token)` — WebSocket connections reuse these stubs since `AuthenticationGraphQlInterceptor.handleConnectionInitialization()` calls the same `JwtDecoder`.

## Design

### Changes to `AbstractIntegrationTest`

**New field:** `@LocalServerPort private int port` — needed to construct the WebSocket URL. Already available since `webEnvironment = RANDOM_PORT`.

**New field:** `List<WebSocketGraphQlTester> activeWsTesters` — tracks all WebSocket testers created during a test for cleanup.

**New `@AfterEach`:** Calls `stop().block()` on every tester in `activeWsTesters`, then clears the list. Runs alongside the existing `truncateAllTables()`.

**New helper: `authenticatedWsTester(String userId)`** — mirrors `authenticatedTester(String userId)` for WebSocket:

```java
protected WebSocketGraphQlTester authenticatedWsTester(String userId) {
    return authenticatedWsTester(userId, userId);
}
```

**New helper: `authenticatedWsTester(String userId, String username)`**

```java
protected WebSocketGraphQlTester authenticatedWsTester(String userId, String username) {
    String token = TOKEN_PREFIX + userId;
    when(jwtDecoder.decode(token)).thenReturn(buildTestJwt(userId, username));

    WebSocketGraphQlTester tester = WebSocketGraphQlTester.builder(
            URI.create("ws://localhost:" + port + "/graphql"),
            new ReactorNettyWebSocketClient())
        .interceptor(new WebSocketGraphQlClientInterceptor() {
            @Override
            public Mono<Object> connectionInitPayload() {
                return Mono.just(Map.of("Authorization", "Bearer " + token));
            }
        })
        .build();

    activeWsTesters.add(tester);
    return tester;
}
```

Key decisions:
- Stubs `jwtDecoder.decode(token)` identically to `authenticatedTester()` — ensures the JWT flows through the real `AuthenticationGraphQlInterceptor.handleConnectionInitialization()` and produces a real `PlaygroundPrincipal`.
- Registers in `activeWsTesters` for automatic cleanup.
- Uses `ReactorNettyWebSocketClient` — works against Spring MVC's WebSocket endpoint.

**New helper: `buildTestJwt(String userId, String username, Duration validity)`** — overload of the existing `buildTestJwt` that accepts a custom validity duration. Needed for JWT expiry tests where the token should expire within the test window (e.g., 2 seconds).

```java
private static Jwt buildTestJwt(String userId, String username, Duration validity) {
    Instant now = Instant.now();
    return Jwt.withTokenValue(TOKEN_PREFIX + userId)
            .header("alg", "none")
            .subject(userId)
            .claim("preferred_username", username)
            .claim("email", username + "@test.example.com")
            .claim("given_name", "Test")
            .claim("family_name", "User")
            .claim("resource_access", Map.of("playground", Map.of("roles", List.of("user"))))
            .issuedAt(now)
            .expiresAt(now.plus(validity))
            .build();
}
```

The existing `buildTestJwt(userId, username)` delegates to this with `Duration.ofSeconds(3600)`.

**New helper: `shortLivedWsTester(String userId, Duration tokenValidity)`** — creates a WebSocket tester with a short-lived JWT for expiry tests:

```java
protected WebSocketGraphQlTester shortLivedWsTester(String userId, Duration tokenValidity) {
    String token = TOKEN_PREFIX + userId;
    when(jwtDecoder.decode(token)).thenReturn(buildTestJwt(userId, userId, tokenValidity));

    WebSocketGraphQlTester tester = WebSocketGraphQlTester.builder(
            URI.create("ws://localhost:" + port + "/graphql"),
            new ReactorNettyWebSocketClient())
        .interceptor(new WebSocketGraphQlClientInterceptor() {
            @Override
            public Mono<Object> connectionInitPayload() {
                return Mono.just(Map.of("Authorization", "Bearer " + token));
            }
        })
        .build();

    activeWsTesters.add(tester);
    return tester;
}
```

### No Changes to `TestGraphQlConfiguration`

The `@GraphQlTest` controller tests are unaffected. They test subscription controller logic in isolation with mocked dependencies — a different concern from end-to-end WebSocket transport testing.

### New Imports in `AbstractIntegrationTest`

```java
import java.net.URI;
import java.util.ArrayList;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.graphql.client.WebSocketGraphQlClientInterceptor;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;
import org.springframework.web.reactive.socket.client.ReactorNettyWebSocketClient;
import reactor.core.publisher.Mono;
```

## Test Patterns

### Subscription end-to-end

```java
@Test
void chatEvents_receivedOverWebSocket() {
    var user1Http = authenticatedTester("user-1");
    var user2Http = authenticatedTester("user-2");
    provisionUser(user1Http);
    provisionUser(user2Http);
    // ... set up DM room, mutual follows, etc.

    var user2Ws = authenticatedWsTester("user-2");

    // 1. Subscribe (verifyLater keeps it active)
    var verifier = StepVerifier.create(
        user2Ws.document("""
            subscription {
              chatEvents { __typename }
            }
            """)
            .executeSubscription()
            .toFlux("chatEvents", Object.class)
    ).expectNextCount(1).thenCancel().verifyLater();

    // 2. Trigger event via HTTP
    user1Http.document("""
        mutation {
          sendChatMessage(input: { chatRoomId: "%s", content: "hello" }) {
            ... on SendChatMessageResponse { chatMessage { id } }
          }
        }
        """.formatted(chatRoomId))
        .execute();

    // 3. Wait for delivery
    verifier.verify(Duration.ofSeconds(5));
}
```

### JWT expiry enforcement

```java
@Test
void webSocket_closedWhenTokenExpires() {
    var user1Http = authenticatedTester("user-1");
    provisionUser(user1Http);

    var wsTester = shortLivedWsTester("user-1", Duration.ofSeconds(2));

    // Start a subscription to keep the connection open
    var flux = wsTester.document("""
        subscription { notificationEvents { __typename } }
        """)
        .executeSubscription()
        .toFlux("notificationEvents", Object.class);

    // The server should close the connection when the JWT expires (~2s)
    StepVerifier.create(flux)
        .expectError()  // WebSocket closed by server
        .verify(Duration.ofSeconds(10));
}
```

### Connection without token

```java
@Test
void webSocket_noToken_connectionStaysOpen() {
    // Build a WebSocket tester with no connection_init payload
    var unauthenticatedWsTester = WebSocketGraphQlTester.builder(
            URI.create("ws://localhost:" + port + "/graphql"),
            new ReactorNettyWebSocketClient())
        .build();
    activeWsTesters.add(unauthenticatedWsTester);

    // Subscription to a public endpoint (if any) should work
    // Or verify that an auth-protected subscription is rejected
}
```

## What This Does NOT Cover

- **Multiple concurrent subscriptions per user** — covered by unit tests on `WebSocketSessionRegistry`
- **Cross-node forced disconnect** — requires pub/sub layer (out of scope, see design.md)
- **Keep-alive ping verification** — hard to assert at the test level; relies on Spring GraphQL's built-in behavior
- **Origin header validation** — deferred (see design.md)
- **`closeAllForUser` triggered by application events** — should be tested when the feature that triggers it is implemented (e.g., admin ban, password change)

## Risks

- **Test speed** — WebSocket connections add real network I/O. Keep subscription integration tests in a dedicated test class to make them easy to skip or parallelize.
- **Port conflicts** — `RANDOM_PORT` mitigates this. No new container or external service needed.
- **Flaky timing** — `StepVerifier.verify(Duration)` with generous timeouts and `Awaitility` for polling mitigate most timing issues. JWT expiry tests use short but not instant durations (2s) to avoid clock-granularity failures.
- **Reactor Netty dependency scope** — `ReactorNettyWebSocketClient` comes from `spring-boot-starter-webflux-test` (already in `build.gradle.kts` as `testImplementation`). No new dependencies.
