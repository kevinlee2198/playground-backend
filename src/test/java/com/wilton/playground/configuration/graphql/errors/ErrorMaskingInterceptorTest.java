package com.wilton.playground.configuration.graphql.errors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;

import graphql.ExecutionResult;
import graphql.GraphQLError;
import graphql.parser.Parser;
import graphql.schema.GraphQLSchema;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.SchemaGenerator;
import graphql.schema.idl.SchemaParser;
import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.reactivestreams.Publisher;
import org.slf4j.MDC;
import org.springframework.graphql.execution.GraphQlSource;
import org.springframework.graphql.execution.SubscriptionPublisherException;
import org.springframework.graphql.server.WebGraphQlResponse;
import org.springframework.graphql.server.WebSocketGraphQlRequest;
import org.springframework.graphql.server.WebSocketSessionInfo;
import org.springframework.graphql.support.DefaultExecutionGraphQlResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.util.LinkedMultiValueMap;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class ErrorMaskingInterceptorTest {

    private static final String MARKER = "leaked-marker";
    private static final String DOCUMENT = "subscription { notificationEvents { __typename } }";
    private static final GraphQLError FAULT =
            GraphQLError.newError().message(MARKER).build();

    private static final GraphQLSchema SCHEMA =
            new SchemaGenerator().makeExecutableSchema(new SchemaParser().parse("""
                            type Query { notificationEvents: String }
                            type Subscription { notificationEvents: NotificationEvent }
                            type NotificationEvent { id: ID }
                            """), RuntimeWiring.MOCKED_WIRING);

    private final ErrorMaskingInterceptor interceptor =
            new ErrorMaskingInterceptor(GraphQlSource.builder(SCHEMA).build());
    private final MockedStatic<Parser> parser = mockStatic(Parser.class, CALLS_REAL_METHODS);

    @AfterEach
    void restoreTheParserAndTheLoggingContext() {
        parser.close();
        MDC.clear();
    }

    @Test
    void aStreamFailureWithoutErrorsOfItsOwn_becomesOneInternalError() {
        Flux<ExecutionResult> events = eventsOf(Flux.error(new IllegalStateException(MARKER)));

        StepVerifier.create(events).verifyErrorSatisfies(ErrorMaskingInterceptorTest::assertOneInternalError);
    }

    @Test
    void aStreamFailureWithErrors_losesItsTextsAndItsCause() {
        Flux<ExecutionResult> events = eventsOf(
                Flux.error(new SubscriptionPublisherException(List.of(FAULT), new IllegalStateException(MARKER))));

        StepVerifier.create(events).verifyErrorSatisfies(ErrorMaskingInterceptorTest::assertOneInternalError);
    }

    @ParameterizedTest
    @ValueSource(strings = {DOCUMENT, "subscription {"})
    void aResponseWithManyErrors_hasItsDocumentParsedOnce(String document) {
        WebGraphQlResponse response = resultOf(document, resultWith(Collections.nCopies(50, FAULT)));

        assertThat(response.getExecutionResult().getErrors())
                .hasSize(50)
                .allSatisfy(ErrorMaskingInterceptorTest::assertInternalError);
        assertParsed(1);
    }

    @Test
    void aResponseWithoutErrors_isNotParsed() {
        resultOf(DOCUMENT, resultWith(List.of()));

        assertParsed(0);
    }

    @Test
    void aSubscriptionWithManyFailingEvents_hasItsDocumentParsedOnce() {
        Flux<ExecutionResult> events = eventsOf(Flux.concat(
                Flux.range(0, 50).map(_ -> resultWith(List.of(FAULT))),
                Flux.error(new SubscriptionPublisherException(List.of(FAULT), new IllegalStateException(MARKER)))));

        StepVerifier.create(events).expectNextCount(50).verifyError(SubscriptionPublisherException.class);
        assertParsed(1);
    }

    private void assertParsed(int times) {
        parser.verify(() -> Parser.parse(anyString()), times(times));
    }

    private static ExecutionResult resultWith(List<GraphQLError> errors) {
        return ExecutionResult.newExecutionResult().errors(errors).build();
    }

    private static void assertInternalError(GraphQLError error) {
        assertThat(error.getErrorType()).isEqualTo(GeneralError.INTERNAL_ERROR);
        assertThat(error.getMessage()).isEqualTo("Something went wrong");
    }

    private static void assertOneInternalError(Throwable failure) {
        assertThat(failure).hasNoCause().hasMessageNotContaining(MARKER);
        assertThat(((SubscriptionPublisherException) failure).getErrors())
                .singleElement()
                .satisfies(ErrorMaskingInterceptorTest::assertInternalError);
    }

    private Flux<ExecutionResult> eventsOf(Publisher<ExecutionResult> source) {
        ExecutionResult result =
                ExecutionResult.newExecutionResult().data(source).build();
        return Flux.from(resultOf(DOCUMENT, result).getExecutionResult().getData());
    }

    private WebGraphQlResponse resultOf(String document, ExecutionResult result) {
        return interceptor
                .intercept(
                        request(document),
                        request -> Mono.just(new WebGraphQlResponse(
                                new DefaultExecutionGraphQlResponse(request.toExecutionInput(), result))))
                .block();
    }

    private static WebSocketGraphQlRequest request(String document) {
        return new WebSocketGraphQlRequest(
                URI.create("/graphql"),
                new HttpHeaders(),
                new LinkedMultiValueMap<>(),
                null,
                Map.of(),
                Map.of("query", document),
                "operation-1",
                Locale.ENGLISH,
                mock(WebSocketSessionInfo.class));
    }
}
