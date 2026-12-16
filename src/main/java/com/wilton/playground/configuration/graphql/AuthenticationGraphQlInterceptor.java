package com.wilton.playground.configuration.graphql;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.configuration.security.PlaygroundPrincipalJwtAuthenticationConverter;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.server.WebGraphQlInterceptor;
import org.springframework.graphql.server.WebGraphQlRequest;
import org.springframework.graphql.server.WebGraphQlResponse;
import org.springframework.graphql.server.WebSocketGraphQlInterceptor;
import org.springframework.graphql.server.WebSocketGraphQlRequest;
import org.springframework.graphql.server.WebSocketSessionInfo;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
public class AuthenticationGraphQlInterceptor implements WebGraphQlInterceptor, WebSocketGraphQlInterceptor {
    private static final Logger log = LoggerFactory.getLogger(AuthenticationGraphQlInterceptor.class);
    private static final String AUTHORIZATION_KEY = "Authorization";
    static final String PRINCIPAL_KEY = "principal";
    static final String BLOCKED_CONTEXT_KEY = "blockedUserContext";

    private final JwtDecoder jwtDecoder;
    private final PlaygroundPrincipalJwtAuthenticationConverter converter;
    private final BlockedUserContext.Factory blockedUserContextFactory;
    private final WebSocketSessionRegistry registry;
    private final WebSocketExpiryScheduler expiryScheduler;

    @Autowired
    public AuthenticationGraphQlInterceptor(
            JwtDecoder jwtDecoder,
            PlaygroundPrincipalJwtAuthenticationConverter converter,
            BlockedUserContext.Factory blockedUserContextFactory,
            WebSocketSessionRegistry registry,
            WebSocketExpiryScheduler expiryScheduler) {
        this.jwtDecoder = jwtDecoder;
        this.converter = converter;
        this.blockedUserContextFactory = blockedUserContextFactory;
        this.registry = registry;
        this.expiryScheduler = expiryScheduler;
    }

    @Override
    public Mono<WebGraphQlResponse> intercept(WebGraphQlRequest request, Chain chain) {
        MDC.put("requestId", UUID.randomUUID().toString());

        if (request instanceof WebSocketGraphQlRequest wsRequest) {
            Object principal = wsRequest.getSessionInfo().getAttributes().get(PRINCIPAL_KEY);
            if (principal instanceof PlaygroundPrincipal sessionPrincipal) {
                PlaygroundPrincipal operationPrincipal = sessionPrincipal.withEmptyAttributes();
                MDC.put("userId", operationPrincipal.id().toString());
                log.debug("WebSocket GraphQL request authenticated for user {}", operationPrincipal.id());
                var auth = new PreAuthenticatedAuthenticationToken(
                        operationPrincipal, null, operationPrincipal.authorities());
                // Every message on the session restores the same SecurityContext captured at the
                // handshake; give this operation its own, or the last operation's principal wins.
                SecurityContext operationContext = new SecurityContextImpl(auth);
                SecurityContextHolder.setContext(operationContext);
                putPrincipalInContext(request, operationPrincipal);
                return chain.next(request)
                        .contextWrite(ctx -> ctx.put(SecurityContext.class.getName(), operationContext))
                        .doFinally(_ -> MDC.clear());
            } else {
                log.debug("WebSocket GraphQL request: anonymous");
                putPrincipalInContext(request, SecurityUtil.getAnonymousUser());
            }
        } else {
            SecurityUtil.getPrincipal()
                    .ifPresentOrElse(
                            principal -> {
                                MDC.put("userId", principal.id().toString());
                                log.debug("HTTP GraphQL request authenticated for user {}", principal.id());
                                putPrincipalInContext(request, principal);
                            },
                            () -> log.debug("HTTP GraphQL request: anonymous"));
        }

        return chain.next(request).doFinally(__ -> MDC.clear());
    }

    private void putPrincipalInContext(WebGraphQlRequest request, PlaygroundPrincipal principal) {
        request.configureExecutionInput((_, builder) -> builder.graphQLContext(ctx -> {
                    ctx.put(PRINCIPAL_KEY, principal);
                    ctx.put(BLOCKED_CONTEXT_KEY, blockedUserContextFor(principal, blockedUserContextFactory));
                })
                .build());
    }

    static BlockedUserContext blockedUserContextFor(
            PlaygroundPrincipal principal, BlockedUserContext.Factory blockedUserContextFactory) {
        return SecurityConstants.ANONYMOUS_USER_ID.equals(principal.id())
                ? BlockedUserContext.empty()
                : blockedUserContextFactory.create(principal.id());
    }

    @Override
    public Mono<Object> handleConnectionInitialization(
            WebSocketSessionInfo sessionInfo, Map<String, Object> connectionInitPayload) {
        Object token = connectionInitPayload.get(AUTHORIZATION_KEY);
        if (token instanceof String tokenString) {
            var result = SecurityUtil.extractAuthenticationResult(tokenString, jwtDecoder, converter)
                    .orElse(null);
            if (result != null) {
                sessionInfo.getAttributes().put(PRINCIPAL_KEY, result.principal());
                registry.associateUser(
                        sessionInfo.getId(), result.principal().id().toString());
                log.info(
                        "WebSocket connection_init authenticated user {} on session {}",
                        result.principal().id(),
                        sessionInfo.getId());
                if (result.tokenExpiry() != null) {
                    expiryScheduler.scheduleExpiry(sessionInfo.getId(), result.tokenExpiry());
                }
            } else {
                log.warn("WebSocket connection_init failed: invalid token on session {}", sessionInfo.getId());
            }
        } else {
            log.warn("WebSocket connection_init: no Authorization token on session {}", sessionInfo.getId());
        }
        return Mono.just(connectionInitPayload);
    }

    @Override
    public void handleConnectionClosed(
            WebSocketSessionInfo sessionInfo, int statusCode, Map<String, Object> connectionInitPayload) {
        log.debug("WebSocket connection closed: session {}, status {}", sessionInfo.getId(), statusCode);
        expiryScheduler.cancelExpiry(sessionInfo.getId());
    }
}
