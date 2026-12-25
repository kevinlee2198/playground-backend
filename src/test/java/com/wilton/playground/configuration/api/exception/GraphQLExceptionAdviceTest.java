package com.wilton.playground.configuration.api.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.exception.RefusedException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.test.TestConstants;
import graphql.GraphQLContext;
import graphql.GraphQLError;
import graphql.Scalars;
import graphql.execution.ExecutionStepInfo;
import graphql.execution.ResultPath;
import graphql.language.Field;
import graphql.language.SourceLocation;
import graphql.schema.DataFetchingEnvironment;
import graphql.schema.GraphQLObjectType;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.graphql.data.method.annotation.support.AnnotatedControllerConfigurer;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;

@ExtendWith(OutputCaptureExtension.class)
class GraphQLExceptionAdviceTest {

    private static final Logger ADVICE_LOGGER = (Logger) LoggerFactory.getLogger(GraphQLExceptionAdvice.class);
    private static final String MARKER = "leaked-marker";
    private static final String ALIAS = "caller-alias";
    private static final SourceLocation LOCATION = new SourceLocation(3, 7);

    private final GraphQLExceptionAdvice advice = new GraphQLExceptionAdvice();
    private final DataFetchingEnvironment env = mock(DataFetchingEnvironment.class);

    @AfterEach
    void restoreTheLogLevel() {
        ADVICE_LOGGER.setLevel(null);
    }

    @BeforeEach
    void setUp() {
        ADVICE_LOGGER.setLevel(Level.DEBUG);
        ExecutionStepInfo stepInfo = mock(ExecutionStepInfo.class);
        when(env.getExecutionStepInfo()).thenReturn(stepInfo);
        when(stepInfo.getPath()).thenReturn(ResultPath.parse("/" + ALIAS));
        when(stepInfo.getObjectType())
                .thenReturn(GraphQLObjectType.newObject()
                        .name("Mutation")
                        .field(field -> field.name("updateGame").type(Scalars.GraphQLString))
                        .build());
        when(env.getField())
                .thenReturn(
                        Field.newField("updateGame").sourceLocation(LOCATION).build());
        when(env.getGraphQlContext()).thenReturn(GraphQLContext.getDefault());
    }

    private static Stream<Arguments> failures() {
        return Stream.of(
                failure(
                        ErrorType.NOT_FOUND,
                        (advice, env) -> advice.handleResourceNotFoundException(
                                new ResourceNotFoundException("game", "id", MARKER), env)),
                failure(
                        ErrorType.FORBIDDEN,
                        (advice, env) -> advice.handleAccessDeniedException(new AccessDeniedException(MARKER), env)),
                failure(
                        ErrorType.UNAUTHORIZED,
                        (advice, env) -> advice.handleInsufficientAuthenticationException(
                                new InsufficientAuthenticationException(MARKER), env)),
                failure(
                        ErrorType.UNAUTHORIZED,
                        (advice, env) ->
                                advice.handleAuthenticationException(new BadCredentialsException(MARKER), env)),
                failure(
                        ErrorType.BAD_REQUEST,
                        (advice, env) -> advice.handleDataIntegrityViolationException(
                                new DataIntegrityViolationException(MARKER, new IllegalStateException(MARKER)), env)),
                failure(
                        ErrorType.BAD_REQUEST,
                        (advice, env) ->
                                advice.handleIllegalArgumentException(new IllegalArgumentException(MARKER), env)),
                failure(
                        ErrorType.BAD_REQUEST,
                        (advice, env) -> advice.handleInvalidInputException(
                                new InvalidInputException("startDate", "NULL_NOT_ALLOWED"), env)),
                failure(
                        ErrorType.BAD_REQUEST,
                        (advice, env) -> advice.handleConstraintViolationException(violated(MARKER), env)));
    }

    @ParameterizedTest
    @MethodSource("failures")
    void everyHandler_answersOnlyClassificationPathAndLocation_andLogsNoTextOfTheCaller(
            ErrorType classification,
            BiFunction<GraphQLExceptionAdvice, DataFetchingEnvironment, GraphQLError> handler,
            CapturedOutput output) {
        assertOnlyTheClassification(handler.apply(advice, env), classification);

        assertThat(output.getAll())
                .contains("Mutation.updateGame")
                .doesNotContain(MARKER)
                .doesNotContain(ALIAS);
    }

    @Test
    void aValueThatDoesNotBind_namesItsFieldInTheLogOnly(CapturedOutput output) {
        BindException exception = new BindException(new Object(), "input");
        exception.addError(new FieldError("input", "$.userId", MARKER, true, null, null, MARKER));

        assertOnlyTheClassification(advice.handleBindException(exception, env), ErrorType.BAD_REQUEST);

        assertThat(output.getAll())
                .contains("Mutation.updateGame: $.userId")
                .doesNotContain(MARKER)
                .doesNotContain(ALIAS);
    }

    @Test
    void aVisitorStoppedByMethodSecurity_isAskedToSignIn() {
        assertOnlyTheClassification(
                advice.handleAccessDeniedException(new AuthorizationDeniedException(MARKER), env),
                ErrorType.UNAUTHORIZED);
    }

    @Test
    void aSignedInPersonStoppedByMethodSecurity_isNotAskedToSignIn() {
        when(env.getGraphQlContext()).thenReturn(GraphQLContext.of(Map.of("principal", TestConstants.principal1())));

        assertOnlyTheClassification(
                advice.handleAccessDeniedException(new AuthorizationDeniedException(MARKER), env), ErrorType.FORBIDDEN);
    }

    @Test
    void aRefusal_isABadRequest_andLogsItsClassOnly(CapturedOutput output) {
        assertOnlyTheClassification(resolved(new MarkedRefusal()), ErrorType.BAD_REQUEST);

        assertThat(output.getAll())
                .contains("Mutation.updateGame: MarkedRefusal")
                .doesNotContain(MARKER)
                .doesNotContain(ALIAS);
    }

    private static class MarkedRefusal extends RefusedException {

        private MarkedRefusal() {
            super(MARKER);
        }
    }

    @Test
    void aMissingThing_staysNotFound_thoughItIsARefusal() {
        assertOnlyTheClassification(resolved(new ResourceNotFoundException("game", "id", MARKER)), ErrorType.NOT_FOUND);
    }

    @Test
    void aBrokenConstraint_isLoggedWithTheClassesOfItsCauses(CapturedOutput output) {
        advice.handleDataIntegrityViolationException(
                new DataIntegrityViolationException(MARKER, new IllegalStateException(MARKER)), env);

        assertThat(output.getAll())
                .contains(DataIntegrityViolationException.class.getName())
                .contains("Caused by: java.lang.IllegalStateException")
                .contains("\tat " + GraphQLExceptionAdviceTest.class.getName());
    }

    private GraphQLError resolved(RuntimeException exception) {
        try (var context = new AnnotationConfigApplicationContext(GraphQLExceptionAdvice.class)) {
            AnnotatedControllerConfigurer configurer = new AnnotatedControllerConfigurer();
            configurer.setApplicationContext(context);
            configurer.afterPropertiesSet();
            List<GraphQLError> errors = configurer
                    .getExceptionResolver()
                    .resolveException(exception, env)
                    .block();
            assertThat(errors).hasSize(1);
            return errors.getFirst();
        }
    }

    private static void assertOnlyTheClassification(GraphQLError error, ErrorType classification) {
        assertThat(error.getErrorType()).isEqualTo(classification);
        assertThat(error.getMessage()).isEqualTo(classification.name());
        assertThat(error.getExtensions()).isNullOrEmpty();
        assertThat(error.getPath()).containsExactly(ALIAS);
        assertThat(error.getLocations()).containsExactly(LOCATION);
    }

    private static Arguments failure(
            ErrorType classification,
            BiFunction<GraphQLExceptionAdvice, DataFetchingEnvironment, GraphQLError> handler) {
        return Arguments.of(classification, handler);
    }

    private static ConstraintViolationException violated(String message) {
        ConstraintViolation<?> violation = mock(ConstraintViolation.class);
        when(violation.getMessage()).thenReturn(message);
        return new ConstraintViolationException(message, Set.of(violation));
    }
}
