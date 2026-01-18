package com.wilton.playground.configuration.graphql;

import com.wilton.playground.common.security.SecurityUtil;
import java.util.Map;
import org.springframework.graphql.server.WebGraphQlInterceptor;
import org.springframework.graphql.server.WebGraphQlRequest;
import org.springframework.graphql.server.WebGraphQlResponse;
import org.springframework.graphql.server.WebSocketGraphQlInterceptor;
import org.springframework.graphql.server.WebSocketSessionInfo;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
public class AuthenticationGraphQlInterceptor implements WebGraphQlInterceptor, WebSocketGraphQlInterceptor {
    @Override
    public Mono<WebGraphQlResponse> intercept(WebGraphQlRequest request, Chain chain) {
        SecurityUtil.getPrincipal()
                .ifPresent(principal -> request.configureExecutionInput((executionInput, builder) ->
                        builder.graphQLContext(contextBuilder -> contextBuilder.put("principal", principal))
                                .build()));
        return chain.next(request);
    }

    @Override
    public Mono<Object> handleConnectionInitialization(
            WebSocketSessionInfo sessionInfo, Map<String, Object> connectionInitPayload) {
        SecurityUtil.getPrincipal()
                .ifPresent(principal -> sessionInfo.getAttributes().put("principal", principal));
        return Mono.just(connectionInitPayload);
    }
}
