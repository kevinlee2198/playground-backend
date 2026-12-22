package com.wilton.playground.configuration.api.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.InvalidInputException;
import graphql.GraphQLError;
import graphql.execution.ExecutionStepInfo;
import graphql.execution.ResultPath;
import graphql.language.Field;
import graphql.schema.DataFetchingEnvironment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.execution.ErrorType;

class GraphQLExceptionAdviceTest {

    private final GraphQLExceptionAdvice advice = new GraphQLExceptionAdvice();

    @Nested
    class HandleInvalidInputException {

        private final DataFetchingEnvironment env = mock(DataFetchingEnvironment.class);

        @BeforeEach
        void setUp() {
            ExecutionStepInfo stepInfo = mock(ExecutionStepInfo.class);
            when(env.getExecutionStepInfo()).thenReturn(stepInfo);
            when(stepInfo.getPath()).thenReturn(ResultPath.parse("/updateGame"));
            when(env.getField()).thenReturn(Field.newField("updateGame").build());
        }

        @Test
        void nullField_leavesFieldOutOfTheExtensions() {
            InvalidInputException exception = new InvalidInputException(null, "NOT_A_LIVESTREAM");

            GraphQLError error = advice.handleInvalidInputException(exception, env);

            assertThat(error.getErrorType()).isEqualTo(ErrorType.BAD_REQUEST);
            assertThat(error.getExtensions())
                    .containsEntry("code", "NOT_A_LIVESTREAM")
                    .doesNotContainKey("field");
        }

        @Test
        void mapsToBadRequestWithFixedMessageNotExceptionMessage() {
            InvalidInputException exception = new InvalidInputException("startDate", "NULL_NOT_ALLOWED");

            GraphQLError error = advice.handleInvalidInputException(exception, env);

            assertThat(error.getErrorType()).isEqualTo(ErrorType.BAD_REQUEST);
            assertThat(error.getMessage()).isEqualTo("This field cannot be cleared.");
            assertThat(error.getMessage()).isNotEqualTo(exception.getMessage());
            assertThat(error.getPath()).containsExactly("updateGame");
            assertThat(error.getExtensions()).containsEntry("field", "startDate");
            assertThat(error.getExtensions()).containsEntry("code", "NULL_NOT_ALLOWED");
        }
    }
}
