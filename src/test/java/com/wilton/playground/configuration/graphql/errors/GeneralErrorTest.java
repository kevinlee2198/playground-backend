package com.wilton.playground.configuration.graphql.errors;

import static org.assertj.core.api.Assertions.assertThat;

import graphql.ErrorClassification;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.graphql.execution.ErrorType;

class GeneralErrorTest {

    private static Stream<Arguments> translations() {
        return Stream.of(
                Arguments.of(graphql.ErrorType.InvalidSyntax, GeneralError.BAD_REQUEST),
                Arguments.of(graphql.ErrorType.ValidationError, GeneralError.BAD_REQUEST),
                Arguments.of(graphql.ErrorType.OperationNotSupported, GeneralError.BAD_REQUEST),
                Arguments.of(
                        ErrorClassification.errorClassification("BadFaithIntrospection"), GeneralError.BAD_REQUEST),
                Arguments.of(
                        ErrorClassification.errorClassification("IntrospectionDisabled"), GeneralError.BAD_REQUEST),
                Arguments.of(graphql.ErrorType.DataFetchingException, GeneralError.INTERNAL_ERROR),
                Arguments.of(graphql.ErrorType.NullValueInNonNullableField, GeneralError.INTERNAL_ERROR),
                Arguments.of(graphql.ErrorType.ExecutionAborted, GeneralError.INTERNAL_ERROR),
                Arguments.of(ErrorType.BAD_REQUEST, GeneralError.BAD_REQUEST),
                Arguments.of(ErrorType.UNAUTHORIZED, GeneralError.UNAUTHORIZED),
                Arguments.of(ErrorType.FORBIDDEN, GeneralError.FORBIDDEN),
                Arguments.of(ErrorType.NOT_FOUND, GeneralError.NOT_FOUND),
                Arguments.of(ErrorType.INTERNAL_ERROR, GeneralError.INTERNAL_ERROR),
                Arguments.of(ErrorClassification.errorClassification("SOMETHING_NEW"), GeneralError.INTERNAL_ERROR));
    }

    @ParameterizedTest
    @MethodSource("translations")
    void of_translatesEveryClassificationOfTheFrameworks(ErrorClassification from, GeneralError to) {
        assertThat(GeneralError.of(from)).isEqualTo(to);
    }

    @ParameterizedTest
    @EnumSource
    void of_keepsItsOwnConstants(GeneralError error) {
        assertThat(GeneralError.of(error)).isEqualTo(error);
    }
}
