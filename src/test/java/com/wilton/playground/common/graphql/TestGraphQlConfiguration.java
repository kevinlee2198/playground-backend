package com.wilton.playground.common.graphql;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.graphql.ExecutionGraphQlService;
import org.springframework.graphql.server.WebGraphQlHandler;
import org.springframework.graphql.test.tester.WebGraphQlTester;
import org.springframework.security.core.context.SecurityContextHolder;

@TestConfiguration
public class TestGraphQlConfiguration {

    @Bean
    public WebGraphQlTester webGraphQlTester(
            ExecutionGraphQlService service, BlockedUserContext.Factory blockedUserContextFactory) {
        WebGraphQlHandler handler = WebGraphQlHandler.builder(service)
                .interceptor((request, chain) -> {
                    var authentication = SecurityContextHolder.getContext().getAuthentication();
                    if (authentication != null
                            && authentication.getPrincipal() instanceof PlaygroundPrincipal principal) {
                        request.configureExecutionInput((executionInput, builder) -> builder.graphQLContext(ctx -> {
                                    ctx.put(SecurityUtil.PRINCIPAL_CONTEXT_KEY, principal);
                                    ctx.put(
                                            SecurityUtil.BLOCKED_CONTEXT_KEY,
                                            blockedUserContextFactory.create(principal.id()));
                                })
                                .build());
                    }
                    return chain.next(request);
                })
                .build();
        return WebGraphQlTester.create(handler);
    }
}
