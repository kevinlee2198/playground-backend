package com.wilton.playground.league.casual.rrule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.league.exception.RRuleInvalidException;
import com.wilton.playground.league.exception.RecurrenceInvalidException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class RruleValidatorTest {

    private static final LocalDate DTSTART_DATE = LocalDate.of(2025, 1, 8);

    private final RruleValidator validator = new RruleValidator();

    @Nested
    class AcceptedRules {

        @Test
        void minimalWeeklyRuleDefaultsIntervalAndByDays() {
            WeeklyRecurrence rule = validator.parse("FREQ=WEEKLY");

            assertThat(rule.intervalWeeks()).isEqualTo(1);
            assertThat(rule.byDay()).isEmpty();
            assertThat(rule.untilDate()).isNull();
            assertThat(rule.count()).isNull();
        }

        @Test
        void parsesIntervalByDayAndCount() {
            WeeklyRecurrence rule = validator.parse("FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,FR;COUNT=10");

            assertThat(rule.intervalWeeks()).isEqualTo(2);
            assertThat(rule.byDay()).containsExactlyInAnyOrder(DayOfWeek.MONDAY, DayOfWeek.FRIDAY);
            assertThat(rule.count()).isEqualTo(10);
            assertThat(rule.untilDate()).isNull();
        }

        @Test
        void parsesUntilAsTheLastDay() {
            WeeklyRecurrence rule = validator.parse("FREQ=WEEKLY;UNTIL=20250630T235959");

            assertThat(rule.untilDate()).isEqualTo(LocalDate.of(2025, 6, 30));
        }

        @Test
        void countAtUpperBoundIsAccepted() {
            WeeklyRecurrence rule = validator.parse("FREQ=WEEKLY;COUNT=260");

            assertThat(rule.count()).isEqualTo(260);
        }
    }

    @Nested
    class RejectedRules {

        @Test
        void rejectsNonWeeklyFrequency() {
            assertThatValidationFails("FREQ=DAILY", "only FREQ=WEEKLY");
        }

        @Test
        void rejectsMissingFrequency() {
            assertThatValidationFails("INTERVAL=1", "only FREQ=WEEKLY");
        }

        @Test
        void rejectsIntervalOutsideSubset() {
            assertThatValidationFails("FREQ=WEEKLY;INTERVAL=3", "INTERVAL must be 1 or 2");
        }

        @Test
        void rejectsUntilTogetherWithCount() {
            assertThatValidationFails(
                    "FREQ=WEEKLY;UNTIL=20250630T235959;COUNT=5", "UNTIL and COUNT are mutually exclusive");
        }

        @ParameterizedTest
        @ValueSource(strings = {"20250630", "20250630T120000", "20250630T235959Z"})
        void rejectsUntilThatIsNotTheEndOfADayWithoutAZone(String until) {
            assertThatValidationFails("FREQ=WEEKLY;UNTIL=" + until, "UNTIL must be the end of a day");
        }

        @Test
        void rejectsCountAboveBound() {
            assertThatValidationFails("FREQ=WEEKLY;COUNT=261", "COUNT must be between 1 and 260");
        }

        @Test
        void rejectsCountBelowOne() {
            assertThatValidationFails("FREQ=WEEKLY;COUNT=0", "COUNT must be between 1 and 260");
        }

        @Test
        void rejectsNonNumericCount() {
            assertThatValidationFails("FREQ=WEEKLY;COUNT=ten", "COUNT must be an integer");
        }

        @Test
        void rejectsByDayOrdinals() {
            assertThatValidationFails("FREQ=WEEKLY;BYDAY=2MO", "unsupported BYDAY value '2MO'");
        }

        @Test
        void rejectsUnknownParts() {
            assertThatValidationFails("FREQ=WEEKLY;WKST=MO", "unsupported part 'WKST'");
        }

        @Test
        void rejectsDuplicateParts() {
            assertThatValidationFails("FREQ=WEEKLY;FREQ=WEEKLY", "duplicate part 'FREQ'");
        }

        @Test
        void rejectsMalformedParts() {
            assertThatValidationFails("FREQ=WEEKLY;BYDAY=", "malformed part 'BYDAY='");
        }

        @Test
        void rejectsGarbage() {
            assertThatValidationFails("not an rrule", "malformed part");
        }

        @Test
        void rejectsBlankRule() {
            assertThatThrownBy(() -> validator.parse("  "))
                    .isInstanceOf(RRuleInvalidException.class)
                    .hasMessageContaining("must not be blank");
        }

        @Test
        void rejectsNullRule() {
            assertThatThrownBy(() -> validator.parse(null))
                    .isInstanceOf(RRuleInvalidException.class)
                    .hasMessageContaining("must not be blank");
        }

        private void assertThatValidationFails(String rrule, String expectedReason) {
            assertThatThrownBy(() -> validator.parse(rrule))
                    .isInstanceOf(RRuleInvalidException.class)
                    .hasMessageContaining(expectedReason);
        }
    }

    @Nested
    class Parse {

        @Test
        void untilBeyondFiveYears_parsesWithoutBound() {
            WeeklyRecurrence rule = validator.parse("FREQ=WEEKLY;UNTIL=20400101T235959");

            assertThat(rule.untilDate()).isEqualTo(LocalDate.of(2040, 1, 1));
        }

        @ParameterizedTest
        @ValueSource(strings = {"FREQ=DAILY", "FREQ=WEEKLY;WKST=MO", "FREQ=WEEKLY;INTERVAL=3", "not an rrule"})
        void ruleOutsideSubset_stillRejected(String rrule) {
            assertThatThrownBy(() -> validator.parse(rrule)).isInstanceOf(RRuleInvalidException.class);
        }
    }

    @Nested
    class Structured {

        @Test
        void intervalThree_outOfRange_onIntervalWeeks() {
            assertThatStructuredFails(
                    new WeeklyRecurrence(3, Set.of(), null, null),
                    RecurrenceField.UNTIL_DATE,
                    RecurrenceField.INTERVAL_WEEKS,
                    RecurrenceInvalidException.OUT_OF_RANGE);
        }

        @ParameterizedTest
        @ValueSource(ints = {0, 261})
        void countZero_and_count261_outOfRange_onCount(int count) {
            assertThatStructuredFails(
                    new WeeklyRecurrence(1, Set.of(), null, count),
                    RecurrenceField.UNTIL_DATE,
                    RecurrenceField.COUNT,
                    RecurrenceInvalidException.OUT_OF_RANGE);
        }

        @Test
        void count260_accepted() {
            assertThatCode(() -> validator.validate(
                            new WeeklyRecurrence(2, Set.of(DayOfWeek.MONDAY), null, 260),
                            DTSTART_DATE,
                            RecurrenceField.UNTIL_DATE))
                    .doesNotThrowAnyException();
        }

        @ParameterizedTest
        @EnumSource(
                value = RecurrenceField.class,
                names = {"UNTIL_DATE", "DTSTART"})
        void untilFiveYearsOneDayOut_tooFar_onGivenField(RecurrenceField untilField) {
            assertThatStructuredFails(
                    untilRule(DTSTART_DATE.plusYears(5).plusDays(1)),
                    untilField,
                    untilField,
                    RecurrenceInvalidException.TOO_FAR);
        }

        @Test
        void untilExactlyFiveYearsAfterDtstartLocalDate_accepted() {
            assertThatCode(() -> validator.validate(
                            untilRule(DTSTART_DATE.plusYears(5)), DTSTART_DATE, RecurrenceField.UNTIL_DATE))
                    .doesNotThrowAnyException();
        }

        @ParameterizedTest
        @EnumSource(
                value = RecurrenceField.class,
                names = {"UNTIL_DATE", "DTSTART"})
        void untilBeforeDtstart_rejected(RecurrenceField untilField) {
            assertThatStructuredFails(
                    untilRule(DTSTART_DATE.minusDays(1)),
                    untilField,
                    untilField,
                    RecurrenceInvalidException.BEFORE_DTSTART);
        }

        @Test
        void untilOnDtstartDay_accepted() {
            assertThatCode(() -> validator.validate(untilRule(DTSTART_DATE), DTSTART_DATE, RecurrenceField.UNTIL_DATE))
                    .doesNotThrowAnyException();
        }

        private static WeeklyRecurrence untilRule(LocalDate untilDate) {
            return new WeeklyRecurrence(1, Set.of(), untilDate, null);
        }

        private void assertThatStructuredFails(
                WeeklyRecurrence rule, RecurrenceField untilField, RecurrenceField expectedField, String expectedCode) {
            assertThatThrownBy(() -> validator.validate(rule, DTSTART_DATE, untilField))
                    .isInstanceOfSatisfying(RecurrenceInvalidException.class, e -> {
                        assertThat(e.getField()).isEqualTo(expectedField);
                        assertThat(e.getCode()).isEqualTo(expectedCode);
                    });
        }
    }
}
