package com.wilton.playground.common.controller.dto.error;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.exception.InvalidInputException;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class InvalidInputErrorTest {

    @Nested
    class MessageFor {

        @Test
        void nullNotAllowed() {
            assertThat(InvalidInputError.messageFor("NULL_NOT_ALLOWED")).isEqualTo("This field cannot be cleared.");
        }

        @Test
        void mustBePositive() {
            assertThat(InvalidInputError.messageFor("MUST_BE_POSITIVE")).isEqualTo("Must be greater than zero.");
        }

        @Test
        void mustBeFuture() {
            assertThat(InvalidInputError.messageFor("MUST_BE_FUTURE")).isEqualTo("Must be in the future.");
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', quoteCharacter = '"', textBlock = """
                INVALID_TIME_ZONE      | Unknown time zone.
                DATE_IN_FUTURE         | Pick a date that has already happened.
                DATE_TOO_OLD           | Pick a date within the last 2 years.
                TIME_NOT_ON_DATE       | The time must fall on the chosen date.
                TIME_IN_FUTURE         | Pick a time that has already passed.
                SIDE_EMPTY             | Give each side a name or add a player.
                SIDE_SIZE              | This side has too many players.
                NAME_NOT_ALLOWED       | Singles sides don't have names.
                NAME_BLANK             | Enter a name.
                DUPLICATE_PLAYER       | This person is already in this game.
                SCORE_INCOMPLETE       | Enter a score for both sides, or skip the score.
                INVALID_SCORE          | This score doesn't match the game's sport.
                VISIBILITY_NOT_ALLOWED | This visibility isn't available for this game.
                """)
        void logGameCodes(String code, String message) {
            assertThat(InvalidInputError.messageFor(code)).isEqualTo(message);
        }

        @Test
        void guestNotFound_message() {
            assertThat(InvalidInputError.messageFor("GUEST_NOT_FOUND")).isEqualTo("This isn't one of your guests.");
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', quoteCharacter = '"', textBlock = """
                START_NOT_EDITABLE    | The date of this game can't be changed here.
                STAT_ENTRY_MODE_FIXED | Stat entry can't be changed on this game.
                DESCRIPTION_TOO_LONG  | Use at most 1,000 characters.
                """)
        void recordedGameUpdateCodes(String code, String message) {
            assertThat(InvalidInputError.messageFor(code)).isEqualTo(message);
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', quoteCharacter = '"', textBlock = """
                PLAYER_NOT_IN_GAME | This person isn't in this game.
                NO_ROWS            | Add at least one player.
                TOO_MANY_ROWS      | At most 200 players can be saved at once.
                """)
        void statsSaveCodes(String code, String message) {
            assertThat(InvalidInputError.messageFor(code)).isEqualTo(message);
        }

        @Test
        void accountsNotSupported_isGone() {
            assertThat(InvalidInputError.messageFor("ACCOUNTS_NOT_SUPPORTED")).isEqualTo("Invalid value.");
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
            InvalidInputException exception = new InvalidInputException("displayName", "NULL_NOT_ALLOWED");

            InvalidInputError error = InvalidInputError.from(exception);

            assertThat(error.field()).isEqualTo("displayName");
            assertThat(error.code()).isEqualTo("NULL_NOT_ALLOWED");
            assertThat(error.message())
                    .isEqualTo("This field cannot be cleared.")
                    .isNotEqualTo(exception.getMessage());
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
