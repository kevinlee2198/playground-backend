package com.wilton.playground.configuration.graphql;

import com.wilton.playground.common.security.SecurityUtil;
import org.springframework.graphql.server.WebGraphQlInterceptor;
import org.springframework.graphql.server.WebGraphQlRequest;
import org.springframework.graphql.server.WebGraphQlResponse;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
public class SecurityGraphQLInterceptor implements WebGraphQlInterceptor {
    @Override
    public Mono<WebGraphQlResponse> intercept(WebGraphQlRequest request, Chain chain) {
        SecurityUtil.getPrincipal()
                .ifPresent(principal -> request.configureExecutionInput((executionInput, builder) ->
                        builder.graphQLContext(contextBuilder -> contextBuilder.put("playgroundPrincipal", principal))
                                .build()));
        return chain.next(request);
    }
}
