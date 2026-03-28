# WebSocket Integration Testing Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add WebSocket subscription integration testing to the existing test infrastructure so that the full pipeline (`connection_init` → JWT → session registry → subscription → event delivery → expiry) can be verified end-to-end.

**Architecture:** Extend `AbstractIntegrationTest` with `WebSocketGraphQlTester` helpers that mirror the existing `authenticatedTester()` pattern. A new `WebSocketSubscriptionIntegrationTest` class contains all WebSocket-specific tests. Uses `ReactorNettyWebSocketClient` + `WebSocketGraphQlClientInterceptor` for `connection_init` JWT auth — the officially recommended approach (no `@AutoConfigureWebSocketGraphQlTester` exists in Spring Boot 4.x).

**Tech Stack:** Spring GraphQL Test (`WebSocketGraphQlTester`), Reactor Test (`StepVerifier`), Spring WebFlux (`ReactorNettyWebSocketClient`), JUnit 5, existing Testcontainers (PostGIS + Cerbos)

---

## File Structure

| Action | File | Responsibility |
|--------|------|----------------|
| Modify | `src/test/java/.../integration/AbstractIntegrationTest.java` | Add WebSocket fields, cleanup, and helper methods |
| Create | `src/test/java/.../integration/WebSocketSubscriptionIntegrationTest.java` | All WebSocket subscription integration tests |

---

### Task 1: Add WebSocket test infrastructure to AbstractIntegrationTest

**Files:**
- Modify: `src/test/java/com/wilton/playground/integration/AbstractIntegrationTest.java`

- [ ] **Step 1: Add new imports and fields**

Add the following imports to `AbstractIntegrationTest`:

```java
import java.net.URI;
import java.util.ArrayList;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.graphql.client.WebSocketGraphQlClientInterceptor;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;
import org.springframework.web.reactive.socket.client.ReactorNettyWebSocketClient;
import reactor.core.publisher.Mono;
```

Add the following fields to the class (after the existing `entityManagerFactory` field):

```java
@LocalServerPort
private int port;

private final List<WebSocketGraphQlTester> activeWsTesters = new ArrayList<>();
```

- [ ] **Step 2: Add `@AfterEach` WebSocket cleanup**

Add a new `@AfterEach` method that closes all WebSocket connections. Place it after the existing `truncateAllTables()`:

```java
@AfterEach
void closeWebSocketConnections() {
    try {
        for (WebSocketGraphQlTester tester : activeWsTesters) {
            try {
                tester.stop().block(Duration.ofSeconds(5));
            } catch (Exception ignored) {
                // Session may already be closed (e.g., server sent 4403 on JWT expiry)
            }
        }
    } finally {
        activeWsTesters.clear();
    }
}
```

- [ ] **Step 3: Add `buildTestJwt` overload with custom validity**

Replace the existing `buildTestJwt(String, String)` method with a two-method pair — a new overload accepting `Duration` and the original delegating to it:

```java
private static Jwt buildTestJwt(String userId, String username) {
    return buildTestJwt(userId, username, Duration.ofSeconds(3600));
}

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

- [ ] **Step 4: Add `authenticatedWsTester` helpers**

Add after the existing `authenticatedTester(String, String)` method:

```java
/**
 * Returns a {@link WebSocketGraphQlTester} that authenticates via {@code connection_init}
 * payload with a Bearer token for the given user ID. Uses the user ID as both the
 * subject and preferred_username claims.
 *
 * <p>The connection is tracked and automatically closed in {@code @AfterEach}.
 */
protected WebSocketGraphQlTester authenticatedWsTester(String userId) {
    return authenticatedWsTester(userId, userId);
}

/**
 * Returns a {@link WebSocketGraphQlTester} that authenticates via {@code connection_init}
 * payload with a Bearer token for the given user ID and username.
 *
 * <p>Stubs the mocked {@link JwtDecoder} identically to {@link #authenticatedTester} —
 * the JWT flows through the real {@code AuthenticationGraphQlInterceptor.handleConnectionInitialization()}
 * and produces a real {@code PlaygroundPrincipal}.
 *
 * <p>The connection is tracked and automatically closed in {@code @AfterEach}.
 */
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

    tester.start().block(Duration.ofSeconds(10));
    activeWsTesters.add(tester);
    return tester;
}
```

- [ ] **Step 5: Add `shortLivedWsTester` helper**

Add after `authenticatedWsTester`:

```java
/**
 * Returns a {@link WebSocketGraphQlTester} with a short-lived JWT for testing
 * token expiry enforcement. The {@code WebSocketExpiryScheduler} will close the
 * connection when the token expires.
 *
 * <p><strong>Stub ordering constraint:</strong> This method overwrites the
 * {@code jwtDecoder.decode()} stub for the given {@code userId}. Call
 * {@link #authenticatedTester} and complete all HTTP setup (user provisioning,
 * game creation, etc.) <em>before</em> calling this method.
 *
 * <p>The connection is tracked and automatically closed in {@code @AfterEach}.
 */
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

    tester.start().block(Duration.ofSeconds(10));
    activeWsTesters.add(tester);
    return tester;
}
```

- [ ] **Step 6: Add `unauthenticatedWsTester` helper**

Add after `shortLivedWsTester`. This is needed because `port` and `activeWsTesters` are `private` — `@Nested` inner classes in subclasses cannot access them directly. Providing a helper keeps field encapsulation clean.

```java
/**
 * Returns a {@link WebSocketGraphQlTester} with no authentication — the {@code connection_init}
 * payload contains no token. Use this to test that auth-protected subscriptions are rejected.
 *
 * <p>The connection is tracked and automatically closed in {@code @AfterEach}.
 */
protected WebSocketGraphQlTester unauthenticatedWsTester() {
    WebSocketGraphQlTester tester = WebSocketGraphQlTester.builder(
                    URI.create("ws://localhost:" + port + "/graphql"),
                    new ReactorNettyWebSocketClient())
            .build();

    tester.start().block(Duration.ofSeconds(10));
    activeWsTesters.add(tester);
    return tester;
}
```

- [ ] **Step 7: Verify compilation**

Run: `./gradlew compileTestJava`

Expected: BUILD SUCCESSFUL — no compilation errors from the new code.

- [ ] **Step 8: Run existing tests to verify no regressions**

Run: `./gradlew test`

Expected: All existing tests pass. The new fields and methods are additive — no existing behavior changed.

- [ ] **Step 9: Commit**

```bash
git add src/test/java/com/wilton/playground/integration/AbstractIntegrationTest.java
git commit -m "feat(test): add WebSocket test infrastructure to AbstractIntegrationTest

Add authenticatedWsTester() and shortLivedWsTester() helpers that mirror
the existing authenticatedTester() for HTTP. WebSocket connections are
tracked and automatically closed in @AfterEach.

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

---

### Task 2: Write `gameEvents` WebSocket subscription test

**Files:**
- Create: `src/test/java/com/wilton/playground/integration/WebSocketSubscriptionIntegrationTest.java`

**Context:**
- `startGame` mutation publishes `GameStartedEvent` via `gameEventPublisher.publishAfterCommit()` (`GameLifecycleServiceImpl:68`)
- `gameEvents(gameId)` subscription performs a Cerbos READ check, then returns `Flux` from `gameEventPublisher.subscribe(gameId)` (`GameSubscriptionController:71-82`)
- `GameEvent` is a GraphQL interface; `GameStartedEvent` is a concrete implementation with `game: Game!` and `occurredAt: DateTime!`
- Events are published after transaction commit — delivery is asynchronous

- [ ] **Step 1: Create test class with `gameEvents` subscription test**

Create `src/test/java/com/wilton/playground/integration/WebSocketSubscriptionIntegrationTest.java`:

```java
package com.wilton.playground.integration;

import java.time.Duration;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

class WebSocketSubscriptionIntegrationTest extends AbstractIntegrationTest {

    private void startGame(HttpGraphQlTester tester, String gameId) {
        tester.document("""
                        mutation {
                          startGame(input: { id: %s }) {
                            ... on StartGameResponse { game { id } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("startGame.game.id")
                .hasValue();
    }

    @Nested
    class GameEvents {

        private static final String USER_ID = "ws-game-user1";

        @Test
        void gameEvents_receivesStartedEventOverWebSocket() throws InterruptedException {
            HttpGraphQlTester userHttp = authenticatedTester(USER_ID);
            provisionUser(userHttp);
            String gameId = createTennisSinglesGameAndGetId(userHttp);

            WebSocketGraphQlTester userWs = authenticatedWsTester(USER_ID);

            Flux<Object> flux = userWs.document("""
                            subscription {
                              gameEvents(gameId: %s) {
                                __typename
                              }
                            }
                            """.formatted(gameId))
                    .executeSubscription()
                    .toFlux("gameEvents", Object.class);

            StepVerifier verifier = StepVerifier.create(flux)
                    .expectNextCount(1)
                    .thenCancel()
                    .verifyLater();

            // Allow WebSocket handshake + connection_init + subscription to complete
            Thread.sleep(500);

            startGame(userHttp, gameId);

            verifier.verify(Duration.ofSeconds(10));
        }
    }
}
```

- [ ] **Step 2: Run test**

Run: `./gradlew test --tests "com.wilton.playground.integration.WebSocketSubscriptionIntegrationTest"`

Expected: PASS — the `gameEvents` subscription receives the `GameStartedEvent` over WebSocket.

- [ ] **Step 3: Commit**

```bash
git add src/test/java/com/wilton/playground/integration/WebSocketSubscriptionIntegrationTest.java
git commit -m "test: add gameEvents WebSocket subscription integration test

Verifies the full pipeline: WebSocket connect -> connection_init JWT ->
subscribe to gameEvents -> startGame mutation triggers GameStartedEvent
-> event delivered over WebSocket.

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

---

### Task 3: Write `notificationEvents` WebSocket subscription test

**Files:**
- Modify: `src/test/java/com/wilton/playground/integration/WebSocketSubscriptionIntegrationTest.java`

**Context:**
- `followUser` mutation creates a `NewFollowerNotification` via `@ApplicationModuleListener` (async, after commit)
- `NotificationEventListener` then calls `notificationEventPublisher.publishAfterCommit()` (`NotificationEventListener:39`)
- Double-async: follow commit → async notification creation → notification commit → event published to sink
- `NotificationEvent` is a concrete GraphQL type with field `notification: Notification!`

- [ ] **Step 1: Add `NotificationEvents` nested class**

Add to `WebSocketSubscriptionIntegrationTest`, after the `GameEvents` nested class:

```java
@Nested
class NotificationEvents {

    private static final String USER1_ID = "ws-notif-user1";
    private static final String USER2_ID = "ws-notif-user2";

    @Test
    void notificationEvents_receivesNewFollowerEventOverWebSocket() throws InterruptedException {
        HttpGraphQlTester user1Http = authenticatedTester(USER1_ID);
        HttpGraphQlTester user2Http = authenticatedTester(USER2_ID);
        provisionUser(user1Http);
        provisionUser(user2Http);

        WebSocketGraphQlTester user2Ws = authenticatedWsTester(USER2_ID);

        Flux<Object> flux = user2Ws.document("""
                        subscription {
                          notificationEvents {
                            __typename
                          }
                        }
                        """)
                .executeSubscription()
                .toFlux("notificationEvents", Object.class);

        StepVerifier verifier = StepVerifier.create(flux)
                .expectNextCount(1)
                .thenCancel()
                .verifyLater();

        // Allow WebSocket handshake + connection_init + subscription to complete
        Thread.sleep(500);

        // user1 follows user2 — triggers NewFollowerNotification for user2
        user1Http.document("""
                        mutation {
                          followUser(input: { userId: "%s" }) {
                            ... on FollowUserResponse {
                              user { id }
                            }
                          }
                        }
                        """.formatted(USER2_ID))
                .execute()
                .path("followUser.user.id")
                .entity(String.class)
                .isEqualTo(USER2_ID);

        // Double-async: follow commit -> notification creation -> event publish
        verifier.verify(Duration.ofSeconds(10));
    }
}
```

- [ ] **Step 2: Run test**

Run: `./gradlew test --tests "com.wilton.playground.integration.WebSocketSubscriptionIntegrationTest"`

Expected: PASS — both `GameEvents` and `NotificationEvents` tests pass.

- [ ] **Step 3: Commit**

```bash
git add src/test/java/com/wilton/playground/integration/WebSocketSubscriptionIntegrationTest.java
git commit -m "test: add notificationEvents WebSocket subscription integration test

Verifies cross-module event delivery: followUser mutation -> async
notification creation -> NotificationEvent delivered over WebSocket.

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

---

### Task 4: Write JWT expiry enforcement test

**Files:**
- Modify: `src/test/java/com/wilton/playground/integration/WebSocketSubscriptionIntegrationTest.java`

**Context:**
- `AuthenticationGraphQlInterceptor.handleConnectionInitialization()` calls `expiryScheduler.scheduleExpiry(sessionId, tokenExpiry)` when the JWT has an `exp` claim (`AuthenticationGraphQlInterceptor:82-84`)
- `WebSocketExpiryScheduler.scheduleExpiry()` uses `TaskScheduler` to close the session at the expiry instant with `CloseStatus(4403, "Forbidden")` (`WebSocketExpiryScheduler`)
- `shortLivedWsTester(userId, Duration.ofSeconds(2))` creates a JWT expiring in 2 seconds

- [ ] **Step 1: Add `JwtExpiry` nested class**

Add to `WebSocketSubscriptionIntegrationTest`, after the `NotificationEvents` nested class:

```java
@Nested
class JwtExpiry {

    private static final String USER_ID = "ws-expiry-user1";

    @Test
    void webSocket_closedWhenTokenExpires() {
        HttpGraphQlTester userHttp = authenticatedTester(USER_ID);
        provisionUser(userHttp);
        String gameId = createTennisSinglesGameAndGetId(userHttp);

        WebSocketGraphQlTester wsTester = shortLivedWsTester(USER_ID, Duration.ofSeconds(2));

        Flux<Object> flux = wsTester.document("""
                        subscription {
                          gameEvents(gameId: %s) {
                            __typename
                          }
                        }
                        """.formatted(gameId))
                .executeSubscription()
                .toFlux("gameEvents", Object.class);

        // Server should close the connection when the 2s JWT expires.
        // WebSocketExpiryScheduler fires CloseStatus 4403 (Forbidden).
        StepVerifier.create(flux)
                .expectError()
                .verify(Duration.ofSeconds(10));
    }
}
```

- [ ] **Step 2: Run test**

Run: `./gradlew test --tests "com.wilton.playground.integration.WebSocketSubscriptionIntegrationTest"`

Expected: PASS — after ~2 seconds the server closes the WebSocket connection, `StepVerifier` receives an error signal.

- [ ] **Step 3: Commit**

```bash
git add src/test/java/com/wilton/playground/integration/WebSocketSubscriptionIntegrationTest.java
git commit -m "test: add JWT expiry WebSocket enforcement integration test

Verifies WebSocketExpiryScheduler closes the connection when the JWT
expires. Uses a 2-second token and asserts the subscription errors.

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

---

### Task 5: Write unauthenticated WebSocket connection test

**Files:**
- Modify: `src/test/java/com/wilton/playground/integration/WebSocketSubscriptionIntegrationTest.java`

**Context:**
- When no `Authorization` key is in `connection_init`, `AuthenticationGraphQlInterceptor.handleConnectionInitialization()` does not set a principal (`AuthenticationGraphQlInterceptor:75-87`)
- Connection is still accepted (server returns `connection_ack`)
- `@PreAuthorize("isAuthenticated()")` on subscription methods rejects the subscription request
- Spring Security converts this to an `AccessDeniedException` which Spring GraphQL maps to a subscription error

- [ ] **Step 1: Add `Authentication` nested class**

Add to `WebSocketSubscriptionIntegrationTest`, after the `JwtExpiry` nested class:

```java
@Nested
class Authentication {

    @Test
    void unauthenticatedSubscription_rejected() {
        WebSocketGraphQlTester unauthenticatedWs = unauthenticatedWsTester();

        Flux<Object> flux = unauthenticatedWs.document("""
                        subscription {
                          notificationEvents {
                            __typename
                          }
                        }
                        """)
                .executeSubscription()
                .toFlux("notificationEvents", Object.class);

        StepVerifier.create(flux)
                .expectError()
                .verify(Duration.ofSeconds(5));
    }
}
```

- [ ] **Step 2: Run test**

Run: `./gradlew test --tests "com.wilton.playground.integration.WebSocketSubscriptionIntegrationTest"`

Expected: PASS — all 4 tests pass (gameEvents, notificationEvents, JWT expiry, unauthenticated).

- [ ] **Step 3: Run full test suite**

Run: `./gradlew test`

Expected: All tests pass — no regressions from the new test class or `AbstractIntegrationTest` changes.

- [ ] **Step 4: Commit**

```bash
git add src/test/java/com/wilton/playground/integration/WebSocketSubscriptionIntegrationTest.java
git commit -m "test: add unauthenticated WebSocket connection integration test

Verifies that an unauthenticated WebSocket connection is rejected when
attempting @PreAuthorize-protected subscriptions.

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```
