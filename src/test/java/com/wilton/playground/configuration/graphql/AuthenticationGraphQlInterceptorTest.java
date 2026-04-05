package com.wilton.playground.configuration.graphql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.configuration.security.PlaygroundPrincipalJwtAuthenticationConverter;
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
    private BlockedUserContext.Factory blockedUserContextFactory;

    @Mock
    private WebSocketSessionRegistry registry;

    @Mock
    private WebSocketExpiryScheduler expiryScheduler;

    private AuthenticationGraphQlInterceptor interceptor;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        interceptor = new AuthenticationGraphQlInterceptor(
                jwtDecoder, converter, blockedUserContextFactory, registry, expiryScheduler);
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
                    .build();

            when(jwtDecoder.decode("test-token")).thenReturn(jwt);
            when(converter.convert(jwt))
                    .thenReturn(new PreAuthenticatedAuthenticationToken(principal, null, principal.authorities()));

            Map<String, Object> payload = Map.of("Authorization", "Bearer test-token");
            Mono<Object> result = interceptor.handleConnectionInitialization(sessionInfo, payload);

            assertThat(result.block()).isEqualTo(payload);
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

            assertThatNoException().isThrownBy(() -> interceptor.handleConnectionClosed(sessionInfo, 1000, Map.of()));

            verify(expiryScheduler).cancelExpiry("session-ghost");
        }
    }
}
