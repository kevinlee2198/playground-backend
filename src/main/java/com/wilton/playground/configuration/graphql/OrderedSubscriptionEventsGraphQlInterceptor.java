package com.wilton.playground.configuration.graphql;

import graphql.execution.SubscriptionExecutionStrategy;
import org.springframework.graphql.server.WebGraphQlInterceptor;
import org.springframework.graphql.server.WebGraphQlRequest;
import org.springframework.graphql.server.WebGraphQlResponse;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Makes graphql-java deliver each subscription's events one at a time, in the order the source published them.
 * Its default delivery calls the next subscriber from whichever thread finishes each event, without a lock, and
 * Spring GraphQL's WebSocket handler feeds those calls into a single-producer queue: two events finishing together
 * lose one silently or close the session ("Queue is full"). Queries and mutations never read this flag.
 */
@Component
public class OrderedSubscriptionEventsGraphQlInterceptor implements WebGraphQlInterceptor {
    @Override
    public Mono<WebGraphQlResponse> intercept(WebGraphQlRequest request, Chain chain) {
        request.configureExecutionInput((_, builder) -> builder.graphQLContext(
                        ctx -> ctx.put(SubscriptionExecutionStrategy.KEEP_SUBSCRIPTION_EVENTS_ORDERED, true))
                .build());
        return chain.next(request);
    }
}
