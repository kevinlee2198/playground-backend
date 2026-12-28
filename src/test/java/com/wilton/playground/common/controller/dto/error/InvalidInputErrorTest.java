package com.wilton.playground.common.controller.dto.error;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.exception.InvalidInputException;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class InvalidInputErrorTest {

    @Nested
    class MessageFor {

        @Test
        void mustBePositive() {
            assertThat(InvalidInputError.messageFor("MUST_BE_POSITIVE")).isEqualTo("Must be greater than zero.");
        }

        @Test
        void mustBeFuture() {
            assertThat(InvalidInputError.messageFor("MUST_BE_FUTURE")).isEqualTo("Must be in the future.");
        }

        @Test
        void unknownCode_fallsBackToGenericMessage() {
            assertThat(InvalidInputError.messageFor("SOMETHING_ELSE")).isEqualTo("Invalid value.");
        }
    }

    @Nested
    class From {

        @Test
        void passesFieldAndCodeThroughAndNeverUsesExceptionMessage() {
            InvalidInputException exception = new InvalidInputException("expiresAt", "MUST_BE_FUTURE");

            InvalidInputError error = InvalidInputError.from(exception);

            assertThat(error.field()).isEqualTo("expiresAt");
            assertThat(error.code()).isEqualTo("MUST_BE_FUTURE");
            assertThat(error.message()).isEqualTo("Must be in the future.").isNotEqualTo(exception.getMessage());
        }

        @Test
        void unknownCode_usesGenericMessageNotExceptionMessage() {
            InvalidInputException exception = new InvalidInputException("title", "WEIRD");

            InvalidInputError error = InvalidInputError.from(exception);

            assertThat(error.code()).isEqualTo("WEIRD");
            assertThat(error.message()).isEqualTo("Invalid value.").isNotEqualTo(exception.getMessage());
        }
    }
}
