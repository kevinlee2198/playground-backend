package com.wilton.playground.configuration.graphql.errors;

import com.wilton.playground.common.logging.FailureLog;
import com.wilton.playground.common.reference.RequestReference;
import graphql.ExecutionResult;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.SerializationError;
import graphql.UnresolvedTypeError;
import graphql.execution.ExecutionId;
import io.micrometer.context.integration.Slf4jThreadLocalAccessor;
import java.util.List;
import java.util.Map;
import org.reactivestreams.Publisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.event.Level;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.graphql.execution.GraphQlSource;
import org.springframework.graphql.execution.SubscriptionPublisherException;
import org.springframework.graphql.server.WebGraphQlInterceptor;
import org.springframework.graphql.server.WebGraphQlRequest;
import org.springframework.graphql.server.WebGraphQlResponse;
import org.springframework.graphql.server.WebSocketGraphQlRequest;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class ErrorMaskingInterceptor implements WebGraphQlInterceptor {

    private static final Logger log = LoggerFactory.getLogger(ErrorMaskingInterceptor.class);

    private final GraphQlSource source;

    @Autowired
    ErrorMaskingInterceptor(GraphQlSource source) {
        this.source = source;
    }

    @Override
    public Mono<WebGraphQlResponse> intercept(WebGraphQlRequest request, Chain chain) {
        String reference = request instanceof WebSocketGraphQlRequest
                ? RequestReference.newReference()
                : (String) request.getAttributes().get(RequestReference.ATTRIBUTE);
        request.executionId(ExecutionId.from(reference));
        request.configureExecutionInput(
                (_, builder) -> builder.graphQLContext(context -> context.put(RequestReference.ATTRIBUTE, reference))
                        .build());
        MDC.put(RequestReference.LOG_KEY, reference);
        return chain.next(request)
                .map(response -> masked(response, reference))
                .contextWrite(context -> context.put(Slf4jThreadLocalAccessor.KEY, MDC.getCopyOfContextMap()));
    }

    private WebGraphQlResponse masked(WebGraphQlResponse response, String reference) {
        ErrorPlace place = new ErrorPlace(response.getExecutionInput(), source.schema());
        ExecutionResult result = response.getExecutionResult();
        if (result.getData() instanceof Publisher<?> events) {
            Flux<ExecutionResult> masked = Flux.from(events)
                    .cast(ExecutionResult.class)
                    .map(event ->
                            event.transform(builder -> builder.errors(masked(event.getErrors(), place, reference))))
                    .onErrorMap(failure -> masked(failure, place, reference));
            return response.transform(builder -> builder.data(masked));
        }
        return response.transform(builder -> builder.errors(masked(result.getErrors(), place, reference)));
    }

    private static List<GraphQLError> masked(List<GraphQLError> errors, ErrorPlace place, String reference) {
        return errors.stream().map(error -> masked(error, place, reference)).toList();
    }

    private static GraphQLError masked(GraphQLError error, ErrorPlace place, String reference) {
        GeneralError general = GeneralError.of(error.getErrorType());
        boolean loggedByAResolver = error.getErrorType() == GeneralError.INTERNAL_ERROR;
        if (general == GeneralError.INTERNAL_ERROR && !loggedByAResolver) {
            write(error, place.of(error), reference);
        }
        GraphqlErrorBuilder<?> builder = newError(general, reference).locations(error.getLocations());
        if (error.getPath() != null) {
            builder.path(error.getPath());
        }
        return builder.build();
    }

    private static void write(GraphQLError error, String place, String reference) {
        switch (error) {
            case SerializationError unfit -> FailureLog.write(log, Level.ERROR, place, reference, unfit.getException());
            case UnresolvedTypeError unresolved ->
                FailureLog.write(log, Level.ERROR, place, reference, unresolved.getException());
            default ->
                log.error(
                        "Failure at {}, reference {}\n{}",
                        place,
                        reference,
                        error.getClass().getName());
        }
    }

    private static SubscriptionPublisherException masked(Throwable failure, ErrorPlace place, String reference) {
        if (failure instanceof SubscriptionPublisherException published) {
            return new SubscriptionPublisherException(masked(published.getErrors(), place, reference), null);
        }
        log.error("{} ended a stream, reference {}", failure.getClass().getName(), reference);
        return new SubscriptionPublisherException(
                List.of(newError(GeneralError.INTERNAL_ERROR, reference).build()), null);
    }

    private static GraphqlErrorBuilder<?> newError(GeneralError general, String reference) {
        return GraphqlErrorBuilder.newError()
                .errorType(general)
                .message(general.text())
                .extensions(Map.of("reference", reference));
    }
}
