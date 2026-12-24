package com.wilton.playground.configuration.graphql.errors;

import com.wilton.playground.common.logging.FailureLog;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.schema.DataFetchingEnvironment;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.graphql.execution.DataFetcherExceptionResolver;
import reactor.core.publisher.Mono;

class RefusedInputResolver implements DataFetcherExceptionResolver {

    private static final Logger log = LoggerFactory.getLogger(RefusedInputResolver.class);

    @Override
    public Mono<List<GraphQLError>> resolveException(Throwable failure, DataFetchingEnvironment env) {
        if (failure instanceof GraphQLError refusal
                && GeneralError.of(refusal.getErrorType()) == GeneralError.BAD_REQUEST) {
            log.debug(
                    "Refused input at {}: {}",
                    FailureLog.place(env),
                    failure.getClass().getSimpleName());
            return Mono.just(List.of(GraphqlErrorBuilder.newError(env)
                    .errorType(GeneralError.BAD_REQUEST)
                    .message(GeneralError.BAD_REQUEST.text())
                    .build()));
        }
        return Mono.empty();
    }
}
