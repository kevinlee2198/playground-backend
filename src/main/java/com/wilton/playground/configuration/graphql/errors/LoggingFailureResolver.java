package com.wilton.playground.configuration.graphql.errors;

import com.wilton.playground.common.logging.FailureLog;
import com.wilton.playground.common.reference.RequestReference;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.schema.DataFetchingEnvironment;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.springframework.graphql.execution.DataFetcherExceptionResolver;
import org.springframework.graphql.execution.SubscriptionExceptionResolver;
import reactor.core.publisher.Mono;

abstract class LoggingFailureResolver implements DataFetcherExceptionResolver, SubscriptionExceptionResolver {

    private final Logger log = LoggerFactory.getLogger(getClass());
    private final GeneralError answer;
    private final Level level;

    LoggingFailureResolver(GeneralError answer, Level level) {
        this.answer = answer;
        this.level = level;
    }

    abstract boolean resolves(Throwable failure);

    @Override
    public Mono<List<GraphQLError>> resolveException(Throwable failure, DataFetchingEnvironment env) {
        if (!resolves(failure)) {
            return Mono.empty();
        }
        FailureLog.write(log, level, FailureLog.place(env), RequestReference.of(env.getGraphQlContext()), failure);
        return Mono.just(answerWith(GraphqlErrorBuilder.newError(env)));
    }

    @Override
    public Mono<List<GraphQLError>> resolveException(Throwable failure) {
        if (!resolves(failure)) {
            return Mono.empty();
        }
        return Mono.deferContextual(context -> {
            FailureLog.write(
                    log,
                    level,
                    "a subscription's stream",
                    context.getOrDefault(RequestReference.ATTRIBUTE, null),
                    failure);
            return Mono.just(answerWith(GraphqlErrorBuilder.newError()));
        });
    }

    private List<GraphQLError> answerWith(GraphqlErrorBuilder<?> error) {
        return List.of(error.errorType(answer).message(answer.text()).build());
    }
}
