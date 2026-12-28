package com.wilton.playground.configuration.graphql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.test.TestConstants;
import graphql.GraphQLContext;
import graphql.execution.SubscriptionExecutionStrategy;
import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.server.WebGraphQlInterceptor;
import org.springframework.graphql.server.WebGraphQlResponse;
import org.springframework.graphql.server.WebSocketGraphQlRequest;
import org.springframework.graphql.server.WebSocketSessionInfo;
import org.springframework.http.HttpHeaders;
import org.springframework.util.LinkedMultiValueMap;
import reactor.core.publisher.Mono;

class OrderedSubscriptionEventsGraphQlInterceptorTest {

    private final OrderedSubscriptionEventsGraphQlInterceptor interceptor =
            new OrderedSubscriptionEventsGraphQlInterceptor();

    @Nested
    class Intercept {

        @Test
        void webSocketRequest_getsKeepSubscriptionEventsOrdered() {
            AtomicReference<GraphQLContext> context = new AtomicReference<>();

            interceptor.intercept(webSocketRequest(), capturingContext(context)).block();

            assertThat(context.get().<Boolean>get(SubscriptionExecutionStrategy.KEEP_SUBSCRIPTION_EVENTS_ORDERED))
                    .isTrue();
        }

        @Test
        void keepsWhatEarlierConfigurersPutInTheContext() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            WebSocketGraphQlRequest request = webSocketRequest();
            request.configureExecutionInput((_, builder) -> builder.graphQLContext(
                            ctx -> ctx.put(SecurityUtil.PRINCIPAL_CONTEXT_KEY, principal))
                    .build());
            AtomicReference<GraphQLContext> context = new AtomicReference<>();

            interceptor.intercept(request, capturingContext(context)).block();

            assertThat(context.get().<PlaygroundPrincipal>get(SecurityUtil.PRINCIPAL_CONTEXT_KEY))
                    .isSameAs(principal);
            assertThat(context.get().<Boolean>get(SubscriptionExecutionStrategy.KEEP_SUBSCRIPTION_EVENTS_ORDERED))
                    .isTrue();
        }

        private WebGraphQlInterceptor.Chain capturingContext(AtomicReference<GraphQLContext> context) {
            return request -> {
                context.set(request.toExecutionInput().getGraphQLContext());
                return Mono.just(mock(WebGraphQlResponse.class));
            };
        }

        private WebSocketGraphQlRequest webSocketRequest() {
            return new WebSocketGraphQlRequest(
                    URI.create("/graphql"),
                    new HttpHeaders(),
                    new LinkedMultiValueMap<>(),
                    null,
                    Map.of(),
                    Map.of("query", "subscription { notificationEvents { notification { __typename } } }"),
                    "operation-1",
                    Locale.ENGLISH,
                    mock(WebSocketSessionInfo.class));
        }
    }
}
