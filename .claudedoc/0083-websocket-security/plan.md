# WebSocket Authentication Security Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Enforce JWT expiry on WebSocket connections, provide a session registry for forced disconnect, and add keep-alive/connection-init-timeout configuration.

**Architecture:** A `SessionTrackingGraphQlWebSocketHandler` (subclass of `GraphQlWebSocketHandler`) captures raw `WebSocketSession` references and stores them in a `WebSocketSessionRegistry`. A `WebSocketExpiryScheduler` schedules session close at JWT `exp` time. The existing `AuthenticationGraphQlInterceptor` is modified to wire the registry and scheduler together on `connection_init`. All new classes live in `configuration.graphql`.

**Tech Stack:** Spring Boot 4, Spring GraphQL 2, Spring Framework 7, Spring Security OAuth2, Java 25, JUnit 5, Mockito, AssertJ

**Design doc:** `.claudedoc/0083-websocket-security/design.md`

---

## File Structure

| File | Responsibility |
|------|---------------|
| **Create:** `src/main/java/.../configuration/graphql/WebSocketSessionRegistry.java` | In-memory registry: sessionId-to-WebSocketSession, userId-to-sessionIds, sessionId-to-userId maps. Close single session or all sessions for a user. Uses `compute()` for atomic cleanup. |
| **Create:** `src/main/java/.../configuration/graphql/WebSocketExpiryScheduler.java` | Schedules delayed session close at JWT `exp` time. Cancels on normal disconnect. Uses `compute()` for atomic futures management. |
| **Create:** `src/main/java/.../configuration/graphql/SessionTrackingGraphQlWebSocketHandler.java` | Subclass of `GraphQlWebSocketHandler` that registers/deregisters raw `WebSocketSession` in registry on connect/close. |
| **Create:** `src/main/java/.../configuration/graphql/GraphQlWebSocketConfiguration.java` | `@Configuration` providing custom `graphQlWebSocketHandler` bean (suppresses auto-config via `@ConditionalOnMissingBean`) and the `webSocketExpiryTaskScheduler` bean. |
| **Modify:** `src/main/java/.../common/security/SecurityUtil.java` | Add `extractAuthenticationResult` returning `AuthenticationResult(principal, tokenExpiry)`. Refactor `extractPrincipalFromToken` to delegate. |
| **Create:** `src/main/java/.../common/security/AuthenticationResult.java` | Record: `PlaygroundPrincipal principal`, `@Nullable Instant tokenExpiry`. |
| **Modify:** `src/main/java/.../configuration/graphql/AuthenticationGraphQlInterceptor.java` | Add registry + scheduler deps. Schedule expiry on auth. Add `handleConnectionClosed` for cleanup (cancel expiry only). |
| **Modify:** `src/main/resources/application.yaml` | Add `keep-alive: 30s` and `connection-init-timeout: 60s`. |
| **Create:** `src/test/java/.../configuration/graphql/WebSocketSessionRegistryTest.java` | Unit tests for registry. |
| **Create:** `src/test/java/.../configuration/graphql/WebSocketExpirySchedulerTest.java` | Unit tests for expiry scheduler. |
| **Create:** `src/test/java/.../configuration/graphql/AuthenticationGraphQlInterceptorTest.java` | Unit tests for modified interceptor. |
| **Create:** `src/test/java/.../configuration/graphql/SessionTrackingGraphQlWebSocketHandlerTest.java` | Unit tests for handler subclass. |
| **Create:** `src/test/java/.../common/security/SecurityUtilExtractPrincipalTest.java` | Unit tests for new SecurityUtil method. |

All paths use the base package `com.wilton.playground`.

---

## Task 1: WebSocketSessionRegistry

**Files:**
- Create: `src/main/java/com/wilton/playground/configuration/graphql/WebSocketSessionRegistry.java`
- Test: `src/test/java/com/wilton/playground/configuration/graphql/WebSocketSessionRegistryTest.java`

### Step 1.1: Write failing tests for registerSession and deregisterSession

- [ ] Create the test file with these tests:

```java
package com.wilton.playground.configuration.graphql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

class WebSocketSessionRegistryTest {

    private WebSocketSessionRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new WebSocketSessionRegistry();
    }

    @Nested
    class RegisterAndDeregister {

        @Test
        void registerSession_storesSession() {
            WebSocketSession session = mock(WebSocketSession.class);
            registry.registerSession("session-1", session);

            assertThat(registry.getSessionCount()).isEqualTo(1);
        }

        @Test
        void deregisterSession_removesSession() {
            WebSocketSession session = mock(WebSocketSession.class);
            registry.registerSession("session-1", session);
            registry.deregisterSession("session-1");

            assertThat(registry.getSessionCount()).isZero();
        }

        @Test
        void deregisterSession_nonExistent_noOp() {
            registry.deregisterSession("non-existent");

            assertThat(registry.getSessionCount()).isZero();
        }
    }
}
```

### Step 1.2: Run tests to verify they fail

- [ ] Run: `./gradlew test --tests "com.wilton.playground.configuration.graphql.WebSocketSessionRegistryTest" 2>&1 | tail -20`
- [ ] Expected: compilation failure — `WebSocketSessionRegistry` does not exist

### Step 1.3: Write minimal WebSocketSessionRegistry (register/deregister only)

- [ ] Create the implementation:

```java
package com.wilton.playground.configuration.graphql;

import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;

@Component
public class WebSocketSessionRegistry {

    private final ConcurrentHashMap<String, WebSocketSession> sessions = new ConcurrentHashMap<>();

    public void registerSession(String sessionId, WebSocketSession session) {
        sessions.put(sessionId, session);
    }

    public void deregisterSession(String sessionId) {
        sessions.remove(sessionId);
    }

    public int getSessionCount() {
        return sessions.size();
    }
}
```

### Step 1.4: Run tests to verify they pass

- [ ] Run: `./gradlew test --tests "com.wilton.playground.configuration.graphql.WebSocketSessionRegistryTest" 2>&1 | tail -20`
- [ ] Expected: 3 tests PASS

### Step 1.5: Add tests for associateUser and deregisterSession userId cleanup

- [ ] Add to `WebSocketSessionRegistryTest`:

```java
    @Nested
    class AssociateUser {

        @Test
        void associateUser_mapsUserToSession() {
            WebSocketSession session = mock(WebSocketSession.class);
            registry.registerSession("session-1", session);
            registry.associateUser("session-1", "user-A");

            assertThat(registry.getSessionIdsForUser("user-A")).containsExactly("session-1");
        }

        @Test
        void associateUser_multipleSessionsSameUser() {
            WebSocketSession s1 = mock(WebSocketSession.class);
            WebSocketSession s2 = mock(WebSocketSession.class);
            registry.registerSession("session-1", s1);
            registry.registerSession("session-2", s2);
            registry.associateUser("session-1", "user-A");
            registry.associateUser("session-2", "user-A");

            assertThat(registry.getSessionIdsForUser("user-A")).containsExactlyInAnyOrder("session-1", "session-2");
        }

        @Test
        void deregisterSession_removesUserMapping() {
            WebSocketSession session = mock(WebSocketSession.class);
            registry.registerSession("session-1", session);
            registry.associateUser("session-1", "user-A");
            registry.deregisterSession("session-1");

            assertThat(registry.getSessionIdsForUser("user-A")).isEmpty();
        }

        @Test
        void deregisterSession_lastSession_userEntryFullyGone() {
            WebSocketSession session = mock(WebSocketSession.class);
            registry.registerSession("session-1", session);
            registry.associateUser("session-1", "user-A");
            registry.deregisterSession("session-1");

            assertThat(registry.getSessionIdsForUser("user-A")).isEmpty();
        }

        @Test
        void associateUser_sessionNeverRegistered_doesNotThrow() {
            assertThatNoException().isThrownBy(
                    () -> registry.associateUser("phantom-session", "user-A"));
        }
    }
```

### Step 1.6: Run tests to verify they fail

- [ ] Run: `./gradlew test --tests "com.wilton.playground.configuration.graphql.WebSocketSessionRegistryTest" 2>&1 | tail -20`
- [ ] Expected: compilation failure — `associateUser`, `getSessionIdsForUser`, `closeAllForUser` do not exist

### Step 1.7: Implement associateUser with atomic userId-to-sessionIds management

- [ ] Replace `WebSocketSessionRegistry` with the full implementation (register, associate, deregister with all three maps):

```java
package com.wilton.playground.configuration.graphql;

import java.io.IOException;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

@Component
public class WebSocketSessionRegistry {
    private static final Logger log = LoggerFactory.getLogger(WebSocketSessionRegistry.class);

    private final ConcurrentHashMap<String, WebSocketSession> sessions = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Set<String>> userSessions = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> sessionToUser = new ConcurrentHashMap<>();

    public void registerSession(String sessionId, WebSocketSession session) {
        sessions.put(sessionId, session);
    }

    public void associateUser(String sessionId, String userId) {
        sessionToUser.put(sessionId, userId);
        userSessions.computeIfAbsent(userId, _ -> ConcurrentHashMap.newKeySet()).add(sessionId);
    }

    public void deregisterSession(String sessionId) {
        sessions.remove(sessionId);
        String userId = sessionToUser.remove(sessionId);
        if (userId != null) {
            userSessions.compute(userId, (_, sessionIds) -> {
                if (sessionIds == null) {
                    return null;
                }
                sessionIds.remove(sessionId);
                return sessionIds.isEmpty() ? null : sessionIds;
            });
        }
    }

    public void closeSession(String sessionId, CloseStatus status) {
        WebSocketSession session = sessions.get(sessionId);
        if (session != null && session.isOpen()) {
            try {
                session.close(status);
            } catch (IOException e) {
                log.warn("Failed to close WebSocket session {}: {}", sessionId, e.getMessage());
            }
        }
    }

    public int closeAllForUser(String userId, CloseStatus status) {
        Set<String> sessionIds = getSessionIdsForUser(userId);
        int closed = 0;
        for (String sessionId : sessionIds) {
            WebSocketSession session = sessions.get(sessionId);
            if (session != null && session.isOpen()) {
                try {
                    session.close(status);
                    closed++;
                } catch (IOException e) {
                    log.warn("Failed to close WebSocket session {} for user {}: {}", sessionId, userId, e.getMessage());
                }
            }
        }
        if (!sessionIds.isEmpty()) {
            log.warn("Closed {} of {} sessions for user {}", closed, sessionIds.size(), userId);
        }
        return closed;
    }

    public Set<String> getSessionIdsForUser(String userId) {
        return Set.copyOf(userSessions.getOrDefault(userId, Collections.emptySet()));
    }

    public int getSessionCount() {
        return sessions.size();
    }
}
```

### Step 1.8: Run tests to verify they pass

- [ ] Run: `./gradlew test --tests "com.wilton.playground.configuration.graphql.WebSocketSessionRegistryTest" 2>&1 | tail -20`
- [ ] Expected: 8 tests PASS

### Step 1.9: Add tests for closeSession and closeAllForUser

- [ ] Add to `WebSocketSessionRegistryTest`:

```java
    @Nested
    class CloseSession {

        @Test
        void closeSession_closesOpenSession() throws IOException {
            WebSocketSession session = mock(WebSocketSession.class);
            when(session.isOpen()).thenReturn(true);
            registry.registerSession("session-1", session);

            registry.closeSession("session-1", new CloseStatus(4403, "Forbidden"));

            verify(session).close(new CloseStatus(4403, "Forbidden"));
        }

        @Test
        void closeSession_skipsAlreadyClosedSession() throws IOException {
            WebSocketSession session = mock(WebSocketSession.class);
            when(session.isOpen()).thenReturn(false);
            registry.registerSession("session-1", session);

            registry.closeSession("session-1", new CloseStatus(4403, "Forbidden"));

            verify(session, never()).close(any());
        }

        @Test
        void closeSession_nonExistentSession_noOp() {
            assertThatNoException().isThrownBy(
                    () -> registry.closeSession("non-existent", new CloseStatus(4403, "Forbidden")));
        }

        @Test
        void closeSession_ioExceptionOnClose_isSwallowed() throws IOException {
            WebSocketSession session = mock(WebSocketSession.class);
            when(session.isOpen()).thenReturn(true);
            doThrow(new IOException("network error")).when(session).close(any());
            registry.registerSession("session-1", session);

            assertThatNoException().isThrownBy(
                    () -> registry.closeSession("session-1", new CloseStatus(4403, "Forbidden")));
        }
    }

    @Nested
    class CloseAllForUser {

        @Test
        void closeAllForUser_closesAllSessionsForUser() throws IOException {
            WebSocketSession s1 = mock(WebSocketSession.class);
            WebSocketSession s2 = mock(WebSocketSession.class);
            when(s1.isOpen()).thenReturn(true);
            when(s2.isOpen()).thenReturn(true);

            registry.registerSession("session-1", s1);
            registry.registerSession("session-2", s2);
            registry.associateUser("session-1", "user-A");
            registry.associateUser("session-2", "user-A");

            CloseStatus status = new CloseStatus(4403, "Forbidden");
            int closed = registry.closeAllForUser("user-A", status);

            assertThat(closed).isEqualTo(2);
            verify(s1).close(status);
            verify(s2).close(status);
        }

        @Test
        void closeAllForUser_unknownUser_returnsZero() {
            int closed = registry.closeAllForUser("unknown", new CloseStatus(4403, "Forbidden"));

            assertThat(closed).isZero();
        }

        @Test
        void closeAllForUser_skipsClosedSessions() throws IOException {
            WebSocketSession open = mock(WebSocketSession.class);
            WebSocketSession closed = mock(WebSocketSession.class);
            when(open.isOpen()).thenReturn(true);
            when(closed.isOpen()).thenReturn(false);

            registry.registerSession("s-open", open);
            registry.registerSession("s-closed", closed);
            registry.associateUser("s-open", "user-A");
            registry.associateUser("s-closed", "user-A");

            CloseStatus status = new CloseStatus(4403, "Forbidden");
            int count = registry.closeAllForUser("user-A", status);

            assertThat(count).isEqualTo(1);
            verify(open).close(status);
            verify(closed, never()).close(any());
        }

        @Test
        void closeAllForUser_ioExceptionOnOneSession_continuesClosingOthers() throws IOException {
            WebSocketSession failing = mock(WebSocketSession.class);
            WebSocketSession succeeding = mock(WebSocketSession.class);
            when(failing.isOpen()).thenReturn(true);
            when(succeeding.isOpen()).thenReturn(true);
            doThrow(new IOException("network error")).when(failing).close(any());

            registry.registerSession("s-fail", failing);
            registry.registerSession("s-ok", succeeding);
            registry.associateUser("s-fail", "user-A");
            registry.associateUser("s-ok", "user-A");

            CloseStatus status = new CloseStatus(4403, "Forbidden");
            int count = registry.closeAllForUser("user-A", status);

            assertThat(count).isEqualTo(1);
            verify(succeeding).close(status);
        }
    }
```

### Step 1.10: Run tests to verify they pass

- [ ] Run: `./gradlew test --tests "com.wilton.playground.configuration.graphql.WebSocketSessionRegistryTest" 2>&1 | tail -20`
- [ ] Expected: 16 tests PASS (all tests should pass — `closeSession` and `closeAllForUser` are already in the implementation from step 1.7)

### Step 1.11: Commit

- [ ] Run:

```bash
git add src/main/java/com/wilton/playground/configuration/graphql/WebSocketSessionRegistry.java src/test/java/com/wilton/playground/configuration/graphql/WebSocketSessionRegistryTest.java
git commit -m "feat(websocket): add WebSocketSessionRegistry with session tracking and forced disconnect (#83)"
```

---

## Task 2: AuthenticationResult record and SecurityUtil refactor

**Files:**
- Create: `src/main/java/com/wilton/playground/common/security/AuthenticationResult.java`
- Modify: `src/main/java/com/wilton/playground/common/security/SecurityUtil.java`
- Test: `src/test/java/com/wilton/playground/common/security/SecurityUtilExtractPrincipalTest.java`

### Step 2.1: Write failing tests for new SecurityUtil return type

- [ ] Create `src/test/java/com/wilton/playground/common/security/SecurityUtilExtractPrincipalTest.java`:

```java
package com.wilton.playground.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.wilton.playground.user.PlaygroundPrincipal;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;

class SecurityUtilExtractPrincipalTest {

    @Mock
    private JwtDecoder jwtDecoder;

    @Mock
    private PlaygroundPrincipalJwtAuthenticationConverter converter;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    private PlaygroundPrincipal createPrincipal(String userId) {
        return new PlaygroundPrincipal(
                userId,
                "testuser",
                "test@example.com",
                "Test",
                "User",
                "Test User",
                Set.of(new SimpleGrantedAuthority("ROLE-USER")),
                Locale.US);
    }

    private Jwt buildJwt(String subject, Instant expiresAt) {
        Jwt.Builder builder = Jwt.withTokenValue("test-token")
                .header("alg", "none")
                .subject(subject)
                .claim("preferred_username", "testuser")
                .claim("email", "test@example.com")
                .claim("given_name", "Test")
                .claim("family_name", "User");
        if (expiresAt != null) {
            builder.expiresAt(expiresAt);
        }
        return builder.build();
    }

    @Nested
    class ExtractAuthenticationResult {

        @Test
        void returnsAuthenticationResultWithPrincipalAndExpiry() {
            Instant expiry = Instant.now().plusSeconds(3600);
            Jwt jwt = buildJwt("user-1", expiry);
            PlaygroundPrincipal principal = createPrincipal("user-1");

            when(jwtDecoder.decode("test-token")).thenReturn(jwt);
            when(converter.convert(jwt))
                    .thenReturn(new PreAuthenticatedAuthenticationToken(principal, null, principal.authorities()));

            Optional<AuthenticationResult> result =
                    SecurityUtil.extractAuthenticationResult("Bearer test-token", jwtDecoder, converter);

            assertThat(result).isPresent();
            assertThat(result.get().principal()).isEqualTo(principal);
            assertThat(result.get().tokenExpiry()).isEqualTo(expiry);
        }

        @Test
        void returnsAuthenticationResultWithNullExpiryWhenJwtHasNoExp() {
            Jwt jwt = buildJwt("user-1", null);
            PlaygroundPrincipal principal = createPrincipal("user-1");

            when(jwtDecoder.decode("test-token")).thenReturn(jwt);
            when(converter.convert(jwt))
                    .thenReturn(new PreAuthenticatedAuthenticationToken(principal, null, principal.authorities()));

            Optional<AuthenticationResult> result =
                    SecurityUtil.extractAuthenticationResult("Bearer test-token", jwtDecoder, converter);

            assertThat(result).isPresent();
            assertThat(result.get().principal()).isEqualTo(principal);
            assertThat(result.get().tokenExpiry()).isNull();
        }

        @Test
        void returnsEmptyOnInvalidToken() {
            when(jwtDecoder.decode(any())).thenThrow(new JwtException("invalid"));

            Optional<AuthenticationResult> result =
                    SecurityUtil.extractAuthenticationResult("Bearer bad-token", jwtDecoder, converter);

            assertThat(result).isEmpty();
        }

        @Test
        void returnsEmptyOnBlankToken() {
            Optional<AuthenticationResult> result =
                    SecurityUtil.extractAuthenticationResult("", jwtDecoder, converter);

            assertThat(result).isEmpty();
        }

        @Test
        void returnsEmptyWhenConverterReturnsNonPlaygroundPrincipal() {
            Instant expiry = Instant.now().plusSeconds(3600);
            Jwt jwt = buildJwt("user-1", expiry);

            when(jwtDecoder.decode("test-token")).thenReturn(jwt);
            when(converter.convert(jwt))
                    .thenReturn(new PreAuthenticatedAuthenticationToken("not-a-playground-principal", null));

            Optional<AuthenticationResult> result =
                    SecurityUtil.extractAuthenticationResult("Bearer test-token", jwtDecoder, converter);

            assertThat(result).isEmpty();
        }
    }

    @Nested
    class LegacyExtractPrincipalFromToken {

        @Test
        void stillReturnsPrincipal() {
            Instant expiry = Instant.now().plusSeconds(3600);
            Jwt jwt = buildJwt("user-1", expiry);
            PlaygroundPrincipal principal = createPrincipal("user-1");

            when(jwtDecoder.decode("test-token")).thenReturn(jwt);
            when(converter.convert(jwt))
                    .thenReturn(new PreAuthenticatedAuthenticationToken(principal, null, principal.authorities()));

            Optional<PlaygroundPrincipal> result =
                    SecurityUtil.extractPrincipalFromToken("Bearer test-token", jwtDecoder, converter);

            assertThat(result).contains(principal);
        }
    }
}
```

### Step 2.2: Run tests to verify they fail

- [ ] Run: `./gradlew test --tests "com.wilton.playground.common.security.SecurityUtilExtractPrincipalTest" 2>&1 | tail -20`
- [ ] Expected: compilation failure — `AuthenticationResult` and `extractAuthenticationResult` do not exist

### Step 2.3: Create AuthenticationResult record

- [ ] Create `src/main/java/com/wilton/playground/common/security/AuthenticationResult.java`:

```java
package com.wilton.playground.common.security;

import com.wilton.playground.user.PlaygroundPrincipal;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

public record AuthenticationResult(PlaygroundPrincipal principal, @Nullable Instant tokenExpiry) {}
```

### Step 2.4: Add extractAuthenticationResult to SecurityUtil and refactor extractPrincipalFromToken

- [ ] In `SecurityUtil.java`, replace the existing `extractPrincipalFromToken` method (lines 65-84) with:

```java
    public static Optional<AuthenticationResult> extractAuthenticationResult(
            String token, JwtDecoder jwtDecoder, PlaygroundPrincipalJwtAuthenticationConverter converter) {
        if (!StringUtils.hasText(token)) {
            return Optional.empty();
        }

        String rawToken = token.startsWith(BEARER_PREFIX) ? token.substring(BEARER_PREFIX.length()) : token;

        try {
            Jwt jwt = jwtDecoder.decode(rawToken);
            Authentication authentication = converter.convert(jwt);
            if (authentication != null && authentication.getPrincipal() instanceof PlaygroundPrincipal principal) {
                return Optional.of(new AuthenticationResult(principal, jwt.getExpiresAt()));
            }
        } catch (JwtException e) {
            log.warn("Failed to decode JWT from WebSocket connection_init: {}", e.getMessage());
        }

        return Optional.empty();
    }

    public static Optional<PlaygroundPrincipal> extractPrincipalFromToken(
            String token, JwtDecoder jwtDecoder, PlaygroundPrincipalJwtAuthenticationConverter converter) {
        return extractAuthenticationResult(token, jwtDecoder, converter).map(AuthenticationResult::principal);
    }
```

Add the import:

```java
import java.time.Instant;
```

### Step 2.5: Run tests to verify they pass

- [ ] Run: `./gradlew test --tests "com.wilton.playground.common.security.SecurityUtilExtractPrincipalTest" 2>&1 | tail -20`
- [ ] Expected: 6 tests PASS

### Step 2.6: Run full test suite to confirm no regressions

- [ ] Run: `./gradlew test 2>&1 | tail -30`
- [ ] Expected: all existing tests still PASS (the old `extractPrincipalFromToken` signature is unchanged — it now delegates)

### Step 2.7: Commit

- [ ] Run:

```bash
git add src/main/java/com/wilton/playground/common/security/AuthenticationResult.java src/main/java/com/wilton/playground/common/security/SecurityUtil.java src/test/java/com/wilton/playground/common/security/SecurityUtilExtractPrincipalTest.java
git commit -m "feat(security): add AuthenticationResult record and extractAuthenticationResult to SecurityUtil (#83)"
```

---

## Task 3: WebSocketExpiryScheduler

**Files:**
- Create: `src/main/java/com/wilton/playground/configuration/graphql/WebSocketExpiryScheduler.java`
- Test: `src/test/java/com/wilton/playground/configuration/graphql/WebSocketExpirySchedulerTest.java`

### Step 3.1: Write failing tests

- [ ] Create `src/test/java/com/wilton/playground/configuration/graphql/WebSocketExpirySchedulerTest.java`:

```java
package com.wilton.playground.configuration.graphql;

import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.concurrent.ScheduledFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.web.socket.CloseStatus;

class WebSocketExpirySchedulerTest {

    private static final CloseStatus FORBIDDEN = new CloseStatus(4403, "Forbidden");

    @Mock
    private TaskScheduler taskScheduler;

    @Mock
    private WebSocketSessionRegistry registry;

    private WebSocketExpiryScheduler expiryScheduler;

    @SuppressWarnings("unchecked")
    private final ScheduledFuture<Object> mockFuture = mock(ScheduledFuture.class);

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        expiryScheduler = new WebSocketExpiryScheduler(taskScheduler, registry);
    }

    @Nested
    class ScheduleExpiry {

        @Test
        void schedulesCloseAtExpiryInstant() {
            Instant expiry = Instant.now().plusSeconds(3600);
            when(taskScheduler.schedule(any(Runnable.class), eq(expiry))).thenReturn(mockFuture);

            expiryScheduler.scheduleExpiry("session-1", expiry);

            verify(taskScheduler).schedule(any(Runnable.class), eq(expiry));
        }

        @Test
        void scheduledRunnableClosesSessionAndSelfCleans() {
            Instant expiry = Instant.now().plusSeconds(3600);
            ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
            when(taskScheduler.schedule(runnableCaptor.capture(), eq(expiry))).thenReturn(mockFuture);

            expiryScheduler.scheduleExpiry("session-1", expiry);
            runnableCaptor.getValue().run();

            verify(registry).closeSession("session-1", FORBIDDEN);
            // After firing, cancel should be a no-op (future was self-cleaned)
            expiryScheduler.cancelExpiry("session-1");
            verify(mockFuture, never()).cancel(anyBoolean());
        }

        @Test
        void replacesExistingScheduleForSameSession() {
            Instant expiry1 = Instant.now().plusSeconds(3600);
            Instant expiry2 = Instant.now().plusSeconds(7200);

            @SuppressWarnings("unchecked")
            ScheduledFuture<Object> firstFuture = mock(ScheduledFuture.class);
            @SuppressWarnings("unchecked")
            ScheduledFuture<Object> secondFuture = mock(ScheduledFuture.class);

            when(taskScheduler.schedule(any(Runnable.class), eq(expiry1))).thenReturn(firstFuture);
            when(taskScheduler.schedule(any(Runnable.class), eq(expiry2))).thenReturn(secondFuture);

            expiryScheduler.scheduleExpiry("session-1", expiry1);
            expiryScheduler.scheduleExpiry("session-1", expiry2);

            verify(firstFuture).cancel(false);
        }

        @Test
        void scheduleExpiry_withAlreadyPastInstant_stillSchedules() {
            Instant pastExpiry = Instant.now().minusSeconds(60);
            when(taskScheduler.schedule(any(Runnable.class), eq(pastExpiry))).thenReturn(mockFuture);

            expiryScheduler.scheduleExpiry("session-1", pastExpiry);

            verify(taskScheduler).schedule(any(Runnable.class), eq(pastExpiry));
        }
    }

    @Nested
    class CancelExpiry {

        @Test
        void cancelsPendingFuture() {
            Instant expiry = Instant.now().plusSeconds(3600);
            when(taskScheduler.schedule(any(Runnable.class), eq(expiry))).thenReturn(mockFuture);

            expiryScheduler.scheduleExpiry("session-1", expiry);
            expiryScheduler.cancelExpiry("session-1");

            verify(mockFuture).cancel(false);
        }

        @Test
        void cancelNonExistentSession_noOp() {
            assertThatNoException().isThrownBy(() -> expiryScheduler.cancelExpiry("non-existent"));
        }
    }
}
```

### Step 3.2: Run tests to verify they fail

- [ ] Run: `./gradlew test --tests "com.wilton.playground.configuration.graphql.WebSocketExpirySchedulerTest" 2>&1 | tail -20`
- [ ] Expected: compilation failure — `WebSocketExpiryScheduler` does not exist

### Step 3.3: Implement WebSocketExpiryScheduler

- [ ] Create `src/main/java/com/wilton/playground/configuration/graphql/WebSocketExpiryScheduler.java`:

```java
package com.wilton.playground.configuration.graphql;

import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;

@Component
public class WebSocketExpiryScheduler {
    private static final Logger log = LoggerFactory.getLogger(WebSocketExpiryScheduler.class);
    private static final CloseStatus FORBIDDEN = new CloseStatus(4403, "Forbidden");

    private final TaskScheduler taskScheduler;
    private final WebSocketSessionRegistry registry;
    private final ConcurrentHashMap<String, ScheduledFuture<?>> futures = new ConcurrentHashMap<>();

    @Autowired
    public WebSocketExpiryScheduler(
            @Qualifier("webSocketExpiryTaskScheduler") TaskScheduler taskScheduler,
            WebSocketSessionRegistry registry) {
        this.taskScheduler = taskScheduler;
        this.registry = registry;
    }

    public void scheduleExpiry(String sessionId, Instant expiry) {
        futures.compute(sessionId, (_, existing) -> {
            if (existing != null) {
                existing.cancel(false);
            }
            return taskScheduler.schedule(
                    () -> {
                        futures.remove(sessionId);
                        log.info("JWT expired for WebSocket session {}, closing with 4403", sessionId);
                        registry.closeSession(sessionId, FORBIDDEN);
                    },
                    expiry);
        });
    }

    public void cancelExpiry(String sessionId) {
        futures.computeIfPresent(sessionId, (_, future) -> {
            future.cancel(false);
            return null;
        });
    }
}
```

### Step 3.4: Run tests to verify they pass

- [ ] Run: `./gradlew test --tests "com.wilton.playground.configuration.graphql.WebSocketExpirySchedulerTest" 2>&1 | tail -20`
- [ ] Expected: 6 tests PASS

### Step 3.5: Commit

- [ ] Run:

```bash
git add src/main/java/com/wilton/playground/configuration/graphql/WebSocketExpiryScheduler.java src/test/java/com/wilton/playground/configuration/graphql/WebSocketExpirySchedulerTest.java
git commit -m "feat(websocket): add WebSocketExpiryScheduler for JWT expiry enforcement (#83)"
```

---

## Task 4: SessionTrackingGraphQlWebSocketHandler and GraphQlWebSocketConfiguration

**Files:**
- Create: `src/main/java/com/wilton/playground/configuration/graphql/SessionTrackingGraphQlWebSocketHandler.java`
- Create: `src/main/java/com/wilton/playground/configuration/graphql/GraphQlWebSocketConfiguration.java`
- Test: `src/test/java/com/wilton/playground/configuration/graphql/SessionTrackingGraphQlWebSocketHandlerTest.java`

### Step 4.1: Write failing tests

The handler subclass extends `GraphQlWebSocketHandler` which requires `WebGraphQlHandler`, `HttpMessageConverter`, and `Duration` constructor params. For unit tests we need to construct a real `WebGraphQlHandler` or mock it sufficiently. Since `GraphQlWebSocketHandler.afterConnectionEstablished` schedules a `Mono.delay` and accesses internal state, the safest unit test approach is to verify the registry calls and use a mock for the delegate behavior by not calling super in tests.

However, since the handler IS-A `GraphQlWebSocketHandler` and the super calls are essential, we test the registry interactions and trust the delegation via `super`. For the unit test, we construct with mocked dependencies and verify registry calls:

- [ ] Create `src/test/java/com/wilton/playground/configuration/graphql/SessionTrackingGraphQlWebSocketHandlerTest.java`:

```java
package com.wilton.playground.configuration.graphql;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.graphql.server.WebGraphQlHandler;
import org.springframework.graphql.server.WebSocketGraphQlInterceptor;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

class SessionTrackingGraphQlWebSocketHandlerTest {

    @Mock
    private WebSocketSessionRegistry registry;

    @Mock
    private WebGraphQlHandler webGraphQlHandler;

    @Mock
    private WebSocketGraphQlInterceptor webSocketInterceptor;

    @SuppressWarnings("unchecked")
    @Mock
    private HttpMessageConverter<Object> jsonConverter;

    private SessionTrackingGraphQlWebSocketHandler handler;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(webGraphQlHandler.getWebSocketInterceptor()).thenReturn(webSocketInterceptor);
        when(jsonConverter.canRead(java.util.Map.class, MediaType.APPLICATION_JSON)).thenReturn(true);
        handler = new SessionTrackingGraphQlWebSocketHandler(
                webGraphQlHandler, jsonConverter, Duration.ofSeconds(60), null, registry);
    }

    @Test
    void afterConnectionEstablished_registersSession() throws Exception {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn("session-1");
        when(session.getAcceptedProtocol()).thenReturn("graphql-transport-ws");
        when(session.isOpen()).thenReturn(true);
        when(session.getTextMessageSizeLimit()).thenReturn(64 * 1024);
        when(session.getAttributes()).thenReturn(new java.util.HashMap<>());

        try {
            handler.afterConnectionEstablished(session);
        } catch (Exception e) {
            // Super may throw due to incomplete mock setup — that's OK,
            // we only need to verify registry was called before super
        }

        verify(registry).registerSession("session-1", session);
    }

    @Test
    void afterConnectionClosed_deregistersSession() throws Exception {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn("session-1");

        try {
            handler.afterConnectionClosed(session, CloseStatus.NORMAL);
        } catch (Exception e) {
            // Super may throw due to incomplete mock setup — that's OK
        }

        verify(registry).deregisterSession("session-1");
    }
}
```

### Step 4.2: Run tests to verify they fail

- [ ] Run: `./gradlew test --tests "com.wilton.playground.configuration.graphql.SessionTrackingGraphQlWebSocketHandlerTest" 2>&1 | tail -20`
- [ ] Expected: compilation failure — `SessionTrackingGraphQlWebSocketHandler` does not exist

### Step 4.3: Implement SessionTrackingGraphQlWebSocketHandler

- [ ] Create `src/main/java/com/wilton/playground/configuration/graphql/SessionTrackingGraphQlWebSocketHandler.java`:

```java
package com.wilton.playground.configuration.graphql;

import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.springframework.graphql.server.WebGraphQlHandler;
import org.springframework.graphql.server.webmvc.GraphQlWebSocketHandler;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

public class SessionTrackingGraphQlWebSocketHandler extends GraphQlWebSocketHandler {

    private final WebSocketSessionRegistry registry;

    public SessionTrackingGraphQlWebSocketHandler(
            WebGraphQlHandler graphQlHandler,
            HttpMessageConverter<Object> converter,
            Duration connectionInitTimeout,
            @Nullable Duration keepAliveDuration,
            WebSocketSessionRegistry registry) {
        super(graphQlHandler, converter, connectionInitTimeout, keepAliveDuration);
        this.registry = registry;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        registry.registerSession(session.getId(), session);
        super.afterConnectionEstablished(session);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus closeStatus) {
        registry.deregisterSession(session.getId());
        super.afterConnectionClosed(session, closeStatus);
    }
}
```

### Step 4.4: Implement GraphQlWebSocketConfiguration

- [ ] Create `src/main/java/com/wilton/playground/configuration/graphql/GraphQlWebSocketConfiguration.java`:

```java
package com.wilton.playground.configuration.graphql;

import java.time.Duration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.graphql.autoconfigure.GraphQlProperties;
import org.springframework.boot.http.converter.autoconfigure.ServerHttpMessageConvertersCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.graphql.server.WebGraphQlHandler;
import org.springframework.graphql.server.webmvc.GraphQlWebSocketHandler;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.HttpMessageConverters;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.SimpleAsyncTaskScheduler;

@Configuration
public class GraphQlWebSocketConfiguration {

    @Bean
    public GraphQlWebSocketHandler graphQlWebSocketHandler(
            WebGraphQlHandler webGraphQlHandler,
            GraphQlProperties properties,
            ObjectProvider<ServerHttpMessageConvertersCustomizer> customizers,
            WebSocketSessionRegistry registry) {
        Duration initTimeout = properties.getWebsocket().getConnectionInitTimeout();
        Duration keepAlive = properties.getWebsocket().getKeepAlive();
        return new SessionTrackingGraphQlWebSocketHandler(
                webGraphQlHandler, getJsonConverter(customizers), initTimeout, keepAlive, registry);
    }

    @Bean("webSocketExpiryTaskScheduler")
    public TaskScheduler webSocketExpiryTaskScheduler() {
        SimpleAsyncTaskScheduler scheduler = new SimpleAsyncTaskScheduler();
        scheduler.setVirtualThreads(true);
        scheduler.setThreadNamePrefix("ws-expiry-");
        return scheduler;
    }

    @SuppressWarnings("unchecked")
    private HttpMessageConverter<Object> getJsonConverter(
            ObjectProvider<ServerHttpMessageConvertersCustomizer> customizers) {
        HttpMessageConverters.ServerBuilder builder =
                HttpMessageConverters.forServer().registerDefaults();
        customizers.forEach(c -> c.customize(builder));
        for (HttpMessageConverter<?> converter : builder.build()) {
            if (converter.canRead(java.util.Map.class, MediaType.APPLICATION_JSON)) {
                return (HttpMessageConverter<Object>) converter;
            }
        }
        throw new IllegalStateException("No JSON HttpMessageConverter found");
    }
}
```

### Step 4.5: Run tests to verify they pass

- [ ] Run: `./gradlew test --tests "com.wilton.playground.configuration.graphql.SessionTrackingGraphQlWebSocketHandlerTest" 2>&1 | tail -20`
- [ ] Expected: 2 tests PASS

### Step 4.6: Commit

- [ ] Run:

```bash
git add src/main/java/com/wilton/playground/configuration/graphql/SessionTrackingGraphQlWebSocketHandler.java src/main/java/com/wilton/playground/configuration/graphql/GraphQlWebSocketConfiguration.java src/test/java/com/wilton/playground/configuration/graphql/SessionTrackingGraphQlWebSocketHandlerTest.java
git commit -m "feat(websocket): add SessionTrackingGraphQlWebSocketHandler subclass and configuration (#83)"
```

---

## Task 5: Modify AuthenticationGraphQlInterceptor

**Files:**
- Modify: `src/main/java/com/wilton/playground/configuration/graphql/AuthenticationGraphQlInterceptor.java`
- Test: `src/test/java/com/wilton/playground/configuration/graphql/AuthenticationGraphQlInterceptorTest.java`

### Step 5.1: Write failing tests for the modified interceptor

- [ ] Create `src/test/java/com/wilton/playground/configuration/graphql/AuthenticationGraphQlInterceptorTest.java`:

```java
package com.wilton.playground.configuration.graphql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipalJwtAuthenticationConverter;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.repository.UserBlockRepository;
import java.time.Instant;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.graphql.server.WebSocketSessionInfo;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import reactor.core.publisher.Mono;

class AuthenticationGraphQlInterceptorTest {

    @Mock
    private JwtDecoder jwtDecoder;

    @Mock
    private PlaygroundPrincipalJwtAuthenticationConverter converter;

    @Mock
    private UserBlockRepository userBlockRepository;

    @Mock
    private WebSocketSessionRegistry registry;

    @Mock
    private WebSocketExpiryScheduler expiryScheduler;

    private AuthenticationGraphQlInterceptor interceptor;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        interceptor = new AuthenticationGraphQlInterceptor(
                jwtDecoder, converter, userBlockRepository, registry, expiryScheduler);
    }

    private PlaygroundPrincipal createPrincipal(String userId) {
        return new PlaygroundPrincipal(
                userId,
                "testuser",
                "test@example.com",
                "Test",
                "User",
                "Test User",
                Set.of(new SimpleGrantedAuthority("ROLE-USER")),
                Locale.US);
    }

    @Nested
    class HandleConnectionInitialization {

        @Test
        void authenticatedConnection_schedulesExpiryAndAssociatesUser() {
            WebSocketSessionInfo sessionInfo = mock(WebSocketSessionInfo.class);
            Map<String, Object> attributes = new HashMap<>();
            when(sessionInfo.getAttributes()).thenReturn(attributes);
            when(sessionInfo.getId()).thenReturn("session-1");

            PlaygroundPrincipal principal = createPrincipal("user-A");
            Instant expiry = Instant.now().plusSeconds(3600);
            Jwt jwt = Jwt.withTokenValue("test-token")
                    .header("alg", "none")
                    .subject("user-A")
                    .expiresAt(expiry)
                    .build();

            when(jwtDecoder.decode("test-token")).thenReturn(jwt);
            when(converter.convert(jwt))
                    .thenReturn(new PreAuthenticatedAuthenticationToken(principal, null, principal.authorities()));

            Map<String, Object> payload = Map.of("Authorization", "Bearer test-token");
            Mono<Object> result = interceptor.handleConnectionInitialization(sessionInfo, payload);

            assertThat(result.block()).isEqualTo(payload);
            assertThat(attributes.get("principal")).isEqualTo(principal);
            verify(registry).associateUser("session-1", "user-A");
            verify(expiryScheduler).scheduleExpiry("session-1", expiry);
        }

        @Test
        void authenticatedConnection_nullExpiry_noScheduling() {
            WebSocketSessionInfo sessionInfo = mock(WebSocketSessionInfo.class);
            Map<String, Object> attributes = new HashMap<>();
            when(sessionInfo.getAttributes()).thenReturn(attributes);
            when(sessionInfo.getId()).thenReturn("session-1");

            PlaygroundPrincipal principal = createPrincipal("user-A");
            Jwt jwt = Jwt.withTokenValue("test-token")
                    .header("alg", "none")
                    .subject("user-A")
                    .build(); // no expiresAt

            when(jwtDecoder.decode("test-token")).thenReturn(jwt);
            when(converter.convert(jwt))
                    .thenReturn(new PreAuthenticatedAuthenticationToken(principal, null, principal.authorities()));

            Map<String, Object> payload = Map.of("Authorization", "Bearer test-token");
            interceptor.handleConnectionInitialization(sessionInfo, payload);

            assertThat(attributes.get("principal")).isEqualTo(principal);
            verify(registry).associateUser("session-1", "user-A");
            verify(expiryScheduler, never()).scheduleExpiry(any(), any());
        }

        @Test
        void unauthenticatedConnection_noSchedulingNoAssociation() {
            WebSocketSessionInfo sessionInfo = mock(WebSocketSessionInfo.class);
            Map<String, Object> attributes = new HashMap<>();
            when(sessionInfo.getAttributes()).thenReturn(attributes);
            when(sessionInfo.getId()).thenReturn("session-1");

            Map<String, Object> payload = Map.of();
            Mono<Object> result = interceptor.handleConnectionInitialization(sessionInfo, payload);

            assertThat(result.block()).isEqualTo(payload);
            assertThat(attributes).doesNotContainKey("principal");
            verify(registry, never()).associateUser(any(), any());
            verify(expiryScheduler, never()).scheduleExpiry(any(), any());
        }
    }

    @Nested
    class HandleConnectionClosed {

        @Test
        void cancelsExpiry() {
            WebSocketSessionInfo sessionInfo = mock(WebSocketSessionInfo.class);
            when(sessionInfo.getId()).thenReturn("session-1");

            interceptor.handleConnectionClosed(sessionInfo, 1000, Map.of());

            verify(expiryScheduler).cancelExpiry("session-1");
        }

        @Test
        void unauthenticatedConnection_closedWithoutAssociation_cleanupIsNoOp() {
            WebSocketSessionInfo sessionInfo = mock(WebSocketSessionInfo.class);
            when(sessionInfo.getId()).thenReturn("session-ghost");

            assertThatNoException().isThrownBy(
                    () -> interceptor.handleConnectionClosed(sessionInfo, 1000, Map.of()));

            verify(expiryScheduler).cancelExpiry("session-ghost");
        }
    }
}
```

### Step 5.2: Run tests to verify they fail

- [ ] Run: `./gradlew test --tests "com.wilton.playground.configuration.graphql.AuthenticationGraphQlInterceptorTest" 2>&1 | tail -20`
- [ ] Expected: compilation failure — constructor signature doesn't match, `handleConnectionClosed` not overridden

### Step 5.3: Modify AuthenticationGraphQlInterceptor

- [ ] Replace the contents of `src/main/java/com/wilton/playground/configuration/graphql/AuthenticationGraphQlInterceptor.java`:

```java
package com.wilton.playground.configuration.graphql;

import com.wilton.playground.common.security.PlaygroundPrincipalJwtAuthenticationConverter;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.repository.UserBlockRepository;
import com.wilton.playground.user.service.BlockedUserContext;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.server.WebGraphQlInterceptor;
import org.springframework.graphql.server.WebGraphQlRequest;
import org.springframework.graphql.server.WebGraphQlResponse;
import org.springframework.graphql.server.WebSocketGraphQlInterceptor;
import org.springframework.graphql.server.WebSocketGraphQlRequest;
import org.springframework.graphql.server.WebSocketSessionInfo;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
public class AuthenticationGraphQlInterceptor implements WebGraphQlInterceptor, WebSocketGraphQlInterceptor {
    private static final String AUTHORIZATION_KEY = "Authorization";
    private static final String PRINCIPAL_KEY = "principal";
    private static final String BLOCKED_CONTEXT_KEY = "blockedUserContext";

    private final JwtDecoder jwtDecoder;
    private final PlaygroundPrincipalJwtAuthenticationConverter converter;
    private final UserBlockRepository userBlockRepository;
    private final WebSocketSessionRegistry registry;
    private final WebSocketExpiryScheduler expiryScheduler;

    @Autowired
    public AuthenticationGraphQlInterceptor(
            JwtDecoder jwtDecoder,
            PlaygroundPrincipalJwtAuthenticationConverter converter,
            UserBlockRepository userBlockRepository,
            WebSocketSessionRegistry registry,
            WebSocketExpiryScheduler expiryScheduler) {
        this.jwtDecoder = jwtDecoder;
        this.converter = converter;
        this.userBlockRepository = userBlockRepository;
        this.registry = registry;
        this.expiryScheduler = expiryScheduler;
    }

    @Override
    public Mono<WebGraphQlResponse> intercept(WebGraphQlRequest request, Chain chain) {
        if (request instanceof WebSocketGraphQlRequest wsRequest) {
            Object principal = wsRequest.getSessionInfo().getAttributes().get(PRINCIPAL_KEY);
            if (principal instanceof PlaygroundPrincipal pp) {
                var auth = new PreAuthenticatedAuthenticationToken(pp, null, pp.authorities());
                SecurityContextHolder.getContext().setAuthentication(auth);
                putPrincipalInContext(request, pp);
            }
        } else {
            SecurityUtil.getPrincipal().ifPresent(principal -> putPrincipalInContext(request, principal));
        }

        return chain.next(request);
    }

    private void putPrincipalInContext(WebGraphQlRequest request, PlaygroundPrincipal principal) {
        request.configureExecutionInput((_, builder) -> builder.graphQLContext(ctx -> {
                    ctx.put(PRINCIPAL_KEY, principal);
                    ctx.put(BLOCKED_CONTEXT_KEY, new BlockedUserContext(principal.id(), userBlockRepository));
                })
                .build());
    }

    @Override
    public Mono<Object> handleConnectionInitialization(
            WebSocketSessionInfo sessionInfo, Map<String, Object> connectionInitPayload) {
        Object token = connectionInitPayload.get(AUTHORIZATION_KEY);
        if (token instanceof String tokenString) {
            SecurityUtil.extractAuthenticationResult(tokenString, jwtDecoder, converter)
                    .ifPresent(result -> {
                        sessionInfo.getAttributes().put(PRINCIPAL_KEY, result.principal());
                        registry.associateUser(sessionInfo.getId(), result.principal().id());
                        if (result.tokenExpiry() != null) {
                            expiryScheduler.scheduleExpiry(sessionInfo.getId(), result.tokenExpiry());
                        }
                    });
        }
        return Mono.just(connectionInitPayload);
    }

    @Override
    public void handleConnectionClosed(
            WebSocketSessionInfo sessionInfo, int statusCode, Map<String, Object> connectionInitPayload) {
        expiryScheduler.cancelExpiry(sessionInfo.getId());
    }
}
```

### Step 5.4: Run tests to verify they pass

- [ ] Run: `./gradlew test --tests "com.wilton.playground.configuration.graphql.AuthenticationGraphQlInterceptorTest" 2>&1 | tail -20`
- [ ] Expected: 5 tests PASS

### Step 5.5: Run full test suite to check for regressions

- [ ] Run: `./gradlew test 2>&1 | tail -30`
- [ ] Expected: all tests PASS. The `@GraphQlTest` slice tests use `TestGraphQlConfiguration` which replaces the interceptor — they don't construct `AuthenticationGraphQlInterceptor` directly. Integration tests use the full Spring context which auto-wires all beans.

### Step 5.6: Commit

- [ ] Run:

```bash
git add src/main/java/com/wilton/playground/configuration/graphql/AuthenticationGraphQlInterceptor.java src/test/java/com/wilton/playground/configuration/graphql/AuthenticationGraphQlInterceptorTest.java
git commit -m "feat(websocket): integrate session registry and expiry scheduling into AuthenticationGraphQlInterceptor (#83)"
```

---

## Task 6: application.yaml keep-alive and connection-init-timeout

**Files:**
- Modify: `src/main/resources/application.yaml`

### Step 6.1: Add WebSocket configuration

- [ ] In `application.yaml`, change the `spring.graphql.websocket` section from:

```yaml
  graphql:
    websocket:
      path: '/graphql'
```

to:

```yaml
  graphql:
    websocket:
      path: '/graphql'
      keep-alive: 30s
      connection-init-timeout: 60s
```

### Step 6.2: Verify the application starts

- [ ] Run: `./gradlew test 2>&1 | tail -30`
- [ ] Expected: all tests PASS

### Step 6.3: Commit

- [ ] Run:

```bash
git add src/main/resources/application.yaml
git commit -m "feat(websocket): add keep-alive and connection-init-timeout configuration (#83)"
```

---

## Task 7: Full build verification

### Step 7.1: Run spotlessApply

- [ ] Run: `./gradlew spotlessApply 2>&1 | tail -10`
- [ ] Expected: formatting applied successfully

### Step 7.2: Run full test suite

- [ ] Run: `./gradlew test 2>&1 | tail -30`
- [ ] Expected: all tests PASS

### Step 7.3: Review diff

- [ ] Run: `git diff main --stat`
- [ ] Verify the changeset matches expectations:
  - 4 new production files (`WebSocketSessionRegistry`, `WebSocketExpiryScheduler`, `SessionTrackingGraphQlWebSocketHandler`, `GraphQlWebSocketConfiguration`)
  - 1 new record (`AuthenticationResult`)
  - 2 modified production files (`AuthenticationGraphQlInterceptor`, `SecurityUtil`)
  - 1 modified config file (`application.yaml`)
  - 5 new test files

### Step 7.4: Final commit if any formatting changes (if needed)

- [ ] If `spotlessApply` changed anything:

```bash
git add -A
git commit -m "style: apply Palantir format (#83)"
```

---

## Deferred: Origin Header Validation

The design doc describes Origin header validation as Tier 2 (defense-in-depth). It's intentionally deferred from this plan because:

1. The bearer token pattern already mitigates Cross-Site WebSocket Hijacking
2. The approach needs its own design decision (HandshakeInterceptor with configurable allowlist, profile-specific overrides)
3. Requires a configurable allowlist (new config property + profile-specific overrides)

This should be a follow-up task after the Tier 1 security work lands.

## Deferred: Integration Tests

The design doc specifies 4 integration tests. These are deferred from this plan because they require WebSocket client test infrastructure that does not yet exist in the project (`AbstractIntegrationTest` only supports `HttpGraphQlTester`). Adding WebSocket integration test support is a separate effort. The unit tests in this plan cover all component-level behavior; integration verification should happen as a follow-up.
