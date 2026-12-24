package com.wilton.playground.configuration.graphql.errors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import graphql.GraphQLError;
import graphql.Scalars;
import graphql.execution.ExecutionStepInfo;
import graphql.execution.ResultPath;
import graphql.language.Field;
import graphql.language.SourceLocation;
import graphql.schema.CoercingParseValueException;
import graphql.schema.DataFetchingEnvironment;
import graphql.schema.GraphQLObjectType;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class RefusedInputResolverTest {

    private static final Logger RESOLVER_LOGGER = (Logger) LoggerFactory.getLogger(RefusedInputResolver.class);
    private static final String MARKER = "leaked-marker";
    private static final String ALIAS = "caller-alias";

    private final RefusedInputResolver resolver = new RefusedInputResolver();
    private final DataFetchingEnvironment env = mock(DataFetchingEnvironment.class);

    @BeforeEach
    void setUp() {
        RESOLVER_LOGGER.setLevel(Level.DEBUG);
        ExecutionStepInfo stepInfo = mock(ExecutionStepInfo.class);
        when(env.getExecutionStepInfo()).thenReturn(stepInfo);
        when(stepInfo.getPath()).thenReturn(ResultPath.parse("/" + ALIAS));
        when(stepInfo.getObjectType())
                .thenReturn(GraphQLObjectType.newObject()
                        .name("Query")
                        .field(field -> field.name("game").type(Scalars.GraphQLString))
                        .build());
        when(env.getField())
                .thenReturn(Field.newField("game")
                        .sourceLocation(new SourceLocation(3, 7))
                        .build());
    }

    @AfterEach
    void restoreTheLogLevel() {
        RESOLVER_LOGGER.setLevel(null);
    }

    @Test
    void refusedInput_isLoggedByFieldAndClassOnly(CapturedOutput output) {
        List<GraphQLError> errors = resolver.resolveException(new CoercingParseValueException(MARKER), env)
                .block();

        assertThat(errors)
                .singleElement()
                .extracting(GraphQLError::getErrorType)
                .isEqualTo(GeneralError.BAD_REQUEST);
        assertThat(output.getAll())
                .containsOnlyOnce("Refused input at Query.game: CoercingParseValueException")
                .doesNotContain(MARKER, ALIAS);
    }

    @Test
    void anotherFailure_isLeftToTheNextResolver() {
        assertThat(resolver.resolveException(new IllegalStateException(MARKER), env)
                        .blockOptional())
                .isEmpty();
    }
}
