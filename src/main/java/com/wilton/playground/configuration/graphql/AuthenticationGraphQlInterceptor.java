package com.wilton.playground.configuration.graphql;

import com.wilton.playground.common.security.PlaygroundPrincipalJwtAuthenticationConverter;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.repository.FriendshipRepository;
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
    private final FriendshipRepository friendshipRepository;

    @Autowired
    public AuthenticationGraphQlInterceptor(
            JwtDecoder jwtDecoder,
            PlaygroundPrincipalJwtAuthenticationConverter converter,
            FriendshipRepository friendshipRepository) {
        this.jwtDecoder = jwtDecoder;
        this.converter = converter;
        this.friendshipRepository = friendshipRepository;
    }

    @Override
    public Mono<WebGraphQlResponse> intercept(WebGraphQlRequest request, Chain chain) {
        // WebSocket requests — propagate session principal into SecurityContext + GraphQL context
        if (request instanceof WebSocketGraphQlRequest wsRequest) {
            Object principal = wsRequest.getSessionInfo().getAttributes().get(PRINCIPAL_KEY);
            if (principal instanceof PlaygroundPrincipal pp) {
                // Set SecurityContext so @PreAuthorize works
                var auth = new PreAuthenticatedAuthenticationToken(pp, null, pp.authorities());
                SecurityContextHolder.getContext().setAuthentication(auth);
                // Set GraphQL context so @AuthenticationPrincipal + @ContextValue work
                putPrincipalInContext(request, pp);
            }
        } else {
            // HTTP requests — extract principal from SecurityContext
            SecurityUtil.getPrincipal().ifPresent(principal -> putPrincipalInContext(request, principal));
        }

        return chain.next(request);
    }

    private void putPrincipalInContext(WebGraphQlRequest request, PlaygroundPrincipal principal) {
        request.configureExecutionInput((_, builder) -> builder.graphQLContext(ctx -> {
                    ctx.put(PRINCIPAL_KEY, principal);
                    ctx.put(BLOCKED_CONTEXT_KEY, new BlockedUserContext(principal.id(), friendshipRepository));
                })
                .build());
    }

    @Override
    public Mono<Object> handleConnectionInitialization(
            WebSocketSessionInfo sessionInfo, Map<String, Object> connectionInitPayload) {
        Object token = connectionInitPayload.get(AUTHORIZATION_KEY);
        if (token instanceof String tokenString) {
            SecurityUtil.extractPrincipalFromToken(tokenString, jwtDecoder, converter)
                    .ifPresent(principal -> sessionInfo.getAttributes().put(PRINCIPAL_KEY, principal));
        }
        return Mono.just(connectionInitPayload);
    }
}
