package com.wilton.playground.configuration.graphql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.configuration.security.PlaygroundPrincipalJwtAuthenticationConverter;
import graphql.GraphQLContext;
import java.net.URI;
import java.time.Instant;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.graphql.server.WebGraphQlInterceptor;
import org.springframework.graphql.server.WebGraphQlResponse;
import org.springframework.graphql.server.WebSocketGraphQlRequest;
import org.springframework.graphql.server.WebSocketSessionInfo;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.util.LinkedMultiValueMap;
import reactor.core.publisher.Mono;

class AuthenticationGraphQlInterceptorTest {

    @Mock
    private JwtDecoder jwtDecoder;

    @Mock
    private PlaygroundPrincipalJwtAuthenticationConverter converter;

    @Mock
    private BlockedUserContext.Factory blockedUserContextFactory;

    @Mock
    private WebSocketExpiryScheduler expiryScheduler;

    private AuthenticationGraphQlInterceptor interceptor;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        interceptor =
                new AuthenticationGraphQlInterceptor(jwtDecoder, converter, blockedUserContextFactory, expiryScheduler);
    }

    @Nested
    class HandleConnectionInitialization {

        @Test
        void authenticatedConnection_storesPrincipalAndSchedulesExpiry() {
            WebSocketSessionInfo sessionInfo = mock(WebSocketSessionInfo.class);
            Map<String, Object> attributes = new HashMap<>();
            when(sessionInfo.getAttributes()).thenReturn(attributes);
            when(sessionInfo.getId()).thenReturn("session-1");

            PlaygroundPrincipal principal = TestConstants.principal(1L);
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

            assertThat(result.blockOptional()).isEmpty();
            assertThat(attributes.get("principal")).isEqualTo(principal);
            verify(expiryScheduler).scheduleExpiry("session-1", expiry);
        }

        @Test
        void authenticatedConnection_nullExpiry_noScheduling() {
            WebSocketSessionInfo sessionInfo = mock(WebSocketSessionInfo.class);
            Map<String, Object> attributes = new HashMap<>();
            when(sessionInfo.getAttributes()).thenReturn(attributes);
            when(sessionInfo.getId()).thenReturn("session-1");

            PlaygroundPrincipal principal = TestConstants.principal(1L);
            Jwt jwt = Jwt.withTokenValue("test-token")
                    .header("alg", "none")
                    .subject("user-A")
                    .build();

            when(jwtDecoder.decode("test-token")).thenReturn(jwt);
            when(converter.convert(jwt))
                    .thenReturn(new PreAuthenticatedAuthenticationToken(principal, null, principal.authorities()));

            Map<String, Object> payload = Map.of("Authorization", "Bearer test-token");
            Mono<Object> result = interceptor.handleConnectionInitialization(sessionInfo, payload);

            assertThat(result.blockOptional()).isEmpty();
            assertThat(attributes.get("principal")).isEqualTo(principal);
            verify(expiryScheduler, never()).scheduleExpiry(any(), any());
        }

        @Test
        void unauthenticatedConnection_noPrincipalNoScheduling() {
            WebSocketSessionInfo sessionInfo = mock(WebSocketSessionInfo.class);
            Map<String, Object> attributes = new HashMap<>();
            when(sessionInfo.getAttributes()).thenReturn(attributes);
            when(sessionInfo.getId()).thenReturn("session-1");

            Map<String, Object> payload = Map.of();
            Mono<Object> result = interceptor.handleConnectionInitialization(sessionInfo, payload);

            assertThat(result.blockOptional()).isEmpty();
            assertThat(attributes).doesNotContainKey("principal");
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
        void unauthenticatedConnection_closed_doesNotThrow() {
            WebSocketSessionInfo sessionInfo = mock(WebSocketSessionInfo.class);
            when(sessionInfo.getId()).thenReturn("session-ghost");

            assertThatNoException().isThrownBy(() -> interceptor.handleConnectionClosed(sessionInfo, 1000, Map.of()));

            verify(expiryScheduler).cancelExpiry("session-ghost");
        }
    }

    @Nested
    class InterceptWebSocketOperation {

        @AfterEach
        void clearSecurityContext() {
            SecurityContextHolder.clearContext();
        }

        @Test
        void authenticatedOperation_getsOwnPrincipalCopyAndSecurityContext() {
            PlaygroundPrincipal sessionPrincipal = TestConstants.principal(1L);
            sessionPrincipal.attributes().put("league.roles", "memoised");
            WebSocketSessionInfo sessionInfo = mock(WebSocketSessionInfo.class);
            when(sessionInfo.getAttributes())
                    .thenReturn(new HashMap<>(Map.of(SecurityUtil.PRINCIPAL_CONTEXT_KEY, sessionPrincipal)));
            when(blockedUserContextFactory.create(any())).thenReturn(mock(BlockedUserContext.class));

            SecurityContext handshakeContext = new SecurityContextImpl(
                    new PreAuthenticatedAuthenticationToken(sessionPrincipal, null, sessionPrincipal.authorities()));
            SecurityContextHolder.setContext(handshakeContext);

            AtomicReference<SecurityContext> reactorContext = new AtomicReference<>();
            AtomicReference<Object> graphQlContextPrincipal = new AtomicReference<>();
            WebGraphQlInterceptor.Chain chain = request -> Mono.deferContextual(ctx -> {
                reactorContext.set(ctx.get(SecurityContext.class.getName()));
                graphQlContextPrincipal.set(
                        request.toExecutionInput().getGraphQLContext().get(SecurityUtil.PRINCIPAL_CONTEXT_KEY));
                return Mono.just(mock(WebGraphQlResponse.class));
            });

            interceptor.intercept(webSocketRequest(sessionInfo), chain).block();

            SecurityContext operationContext = reactorContext.get();
            assertThat(operationContext).isNotNull().isNotSameAs(handshakeContext);
            PlaygroundPrincipal operationPrincipal =
                    (PlaygroundPrincipal) operationContext.getAuthentication().getPrincipal();
            assertThat(operationPrincipal).isEqualTo(sessionPrincipal).isNotSameAs(sessionPrincipal);
            assertThat(operationPrincipal.attributes()).isEmpty();
            assertThat(operationPrincipal.authorities())
                    .isNotEmpty()
                    .containsExactlyInAnyOrderElementsOf(sessionPrincipal.authorities());
            assertThat(sessionPrincipal.attributes()).containsKey("league.roles");
            assertThat(handshakeContext.getAuthentication().getPrincipal()).isSameAs(sessionPrincipal);
            assertThat(graphQlContextPrincipal.get()).isSameAs(operationPrincipal);
        }

        @Test
        void aVisitorsOperation_findsNobodyInTheContext_asOverHttp() {
            WebSocketSessionInfo sessionInfo = mock(WebSocketSessionInfo.class);
            when(sessionInfo.getAttributes()).thenReturn(new HashMap<>());
            AtomicReference<GraphQLContext> context = new AtomicReference<>();
            WebGraphQlInterceptor.Chain chain = request -> {
                context.set(request.toExecutionInput().getGraphQLContext());
                return Mono.just(mock(WebGraphQlResponse.class));
            };

            interceptor.intercept(webSocketRequest(sessionInfo), chain).block();

            assertThat(context.get().hasKey(SecurityUtil.PRINCIPAL_CONTEXT_KEY)).isFalse();
            assertThat(context.get().hasKey(AuthenticationGraphQlInterceptor.BLOCKED_CONTEXT_KEY))
                    .isFalse();
            verifyNoInteractions(blockedUserContextFactory);
        }

        private WebSocketGraphQlRequest webSocketRequest(WebSocketSessionInfo sessionInfo) {
            return new WebSocketGraphQlRequest(
                    URI.create("/graphql"),
                    new HttpHeaders(),
                    new LinkedMultiValueMap<>(),
                    null,
                    Map.of(),
                    Map.of("query", "{ __typename }"),
                    "operation-1",
                    Locale.ENGLISH,
                    sessionInfo);
        }
    }
}
