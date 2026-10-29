package com.wilton.playground.league.casual.rrule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.league.exception.RRuleInvalidException;
import com.wilton.playground.league.exception.RecurrenceInvalidException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class RruleValidatorTest {

    private static final Instant DTSTART = Instant.parse("2025-01-08T15:00:00Z");

    private final RruleValidator validator = new RruleValidator();

    @Nested
    class AcceptedRules {

        @Test
        void minimalWeeklyRuleDefaultsIntervalAndByDays() {
            RruleSubset subset = validator.parse("FREQ=WEEKLY");

            assertThat(subset.interval()).isEqualTo(1);
            assertThat(subset.byDays()).isEmpty();
            assertThat(subset.until()).isNull();
            assertThat(subset.count()).isNull();
        }

        @Test
        void parsesIntervalByDayAndCount() {
            RruleSubset subset = validator.parse("FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,FR;COUNT=10");

            assertThat(subset.interval()).isEqualTo(2);
            assertThat(subset.byDays()).containsExactlyInAnyOrder(DayOfWeek.MONDAY, DayOfWeek.FRIDAY);
            assertThat(subset.count()).isEqualTo(10);
            assertThat(subset.until()).isNull();
        }

        @Test
        void parsesUntilAsUtcInstant() {
            RruleSubset subset = validator.parse("FREQ=WEEKLY;UNTIL=20250630T120000Z");

            assertThat(subset.until()).isEqualTo(Instant.parse("2025-06-30T12:00:00Z"));
        }

        @Test
        void countAtUpperBoundIsAccepted() {
            RruleSubset subset = validator.parse("FREQ=WEEKLY;COUNT=260");

            assertThat(subset.count()).isEqualTo(260);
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
                    "FREQ=WEEKLY;UNTIL=20250630T120000Z;COUNT=5", "UNTIL and COUNT are mutually exclusive");
        }

        @Test
        void rejectsUntilInNonUtcForm() {
            assertThatValidationFails("FREQ=WEEKLY;UNTIL=20250630", "UTC form");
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
            RruleSubset subset = validator.parse("FREQ=WEEKLY;UNTIL=20400101T000000Z");

            assertThat(subset.until()).isEqualTo(Instant.parse("2040-01-01T00:00:00Z"));
        }

        @ParameterizedTest
        @ValueSource(strings = {"FREQ=DAILY", "FREQ=WEEKLY;WKST=MO", "FREQ=WEEKLY;INTERVAL=3", "not an rrule"})
        void ruleOutsideSubset_stillRejected(String rrule) {
            assertThatThrownBy(() -> validator.parse(rrule)).isInstanceOf(RRuleInvalidException.class);
        }
    }

    @Nested
    class Structured {

        private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

        /** Wednesday 2025-01-08 10:00 in New York. */
        private static final LocalDate DTSTART_LOCAL_DATE = LocalDate.of(2025, 1, 8);

        @Test
        void intervalThree_outOfRange_onIntervalWeeks() {
            assertThatStructuredFails(
                    new RruleSubset(3, Set.of(), null, null),
                    RecurrenceField.UNTIL_DATE,
                    RecurrenceField.INTERVAL_WEEKS,
                    RecurrenceInvalidException.OUT_OF_RANGE);
        }

        @ParameterizedTest
        @ValueSource(ints = {0, 261})
        void countZero_and_count261_outOfRange_onCount(int count) {
            assertThatStructuredFails(
                    new RruleSubset(1, Set.of(), null, count),
                    RecurrenceField.UNTIL_DATE,
                    RecurrenceField.COUNT,
                    RecurrenceInvalidException.OUT_OF_RANGE);
        }

        @Test
        void count260_accepted() {
            assertThatCode(() -> validator.validate(
                            new RruleSubset(2, Set.of(DayOfWeek.MONDAY), null, 260),
                            DTSTART,
                            NEW_YORK,
                            RecurrenceField.UNTIL_DATE))
                    .doesNotThrowAnyException();
        }

        @ParameterizedTest
        @EnumSource(
                value = RecurrenceField.class,
                names = {"UNTIL_DATE", "DTSTART"})
        void untilFiveYearsOneDayOut_tooFar_onGivenField(RecurrenceField untilField) {
            assertThatStructuredFails(
                    untilRule(DTSTART_LOCAL_DATE.plusYears(5).plusDays(1)),
                    untilField,
                    untilField,
                    RecurrenceInvalidException.TOO_FAR);
        }

        @Test
        void untilExactlyFiveYearsAfterDtstartLocalDate_accepted() {
            // End of 2030-01-08 in New York is after the instant dtstart + 5 years: the cap is on local dates.
            assertThatCode(() -> validator.validate(
                            untilRule(DTSTART_LOCAL_DATE.plusYears(5)), DTSTART, NEW_YORK, RecurrenceField.UNTIL_DATE))
                    .doesNotThrowAnyException();
        }

        @ParameterizedTest
        @EnumSource(
                value = RecurrenceField.class,
                names = {"UNTIL_DATE", "DTSTART"})
        void untilBeforeDtstart_rejected(RecurrenceField untilField) {
            assertThatStructuredFails(
                    untilRule(DTSTART_LOCAL_DATE.minusDays(1)),
                    untilField,
                    untilField,
                    RecurrenceInvalidException.BEFORE_DTSTART);
        }

        @Test
        void untilOnDtstartDay_accepted() {
            assertThatCode(() -> validator.validate(
                            untilRule(DTSTART_LOCAL_DATE), DTSTART, NEW_YORK, RecurrenceField.UNTIL_DATE))
                    .doesNotThrowAnyException();
        }

        @Test
        void untilOnDtstartLocalDay_acceptedWhenDtstartUtcDateIsLater() {
            // 21:00 on 2025-01-08 in New York is 02:00 on 2025-01-09 UTC. Guards against comparing
            // until's local date with dtstart's UTC date; a pure UTC-date comparison would also accept
            // this (until is 2025-01-09T04:59:59Z) — the Tokyo case below discriminates that.
            Instant lateDtstart = Instant.parse("2025-01-09T02:00:00Z");

            assertThatCode(() -> validator.validate(
                            untilRule(DTSTART_LOCAL_DATE), lateDtstart, NEW_YORK, RecurrenceField.UNTIL_DATE))
                    .doesNotThrowAnyException();
        }

        @Test
        void untilBeforeDtstartLocalDay_rejectedEastOfUtc() {
            // 08:00 on 2025-01-08 in Tokyo is 23:00 on 2025-01-07 UTC; end of 2025-01-07 in Tokyo is
            // 14:59:59Z the same UTC day, so a UTC-date comparison would accept this rule.
            ZoneId tokyo = ZoneId.of("Asia/Tokyo");
            Instant dtstart = Instant.parse("2025-01-07T23:00:00Z");
            Instant until = ZonedDateTime.of(LocalDate.of(2025, 1, 7), LocalTime.of(23, 59, 59), tokyo)
                    .toInstant();

            assertThatThrownBy(() -> validator.validate(
                            new RruleSubset(1, Set.of(), until, null), dtstart, tokyo, RecurrenceField.UNTIL_DATE))
                    .isInstanceOfSatisfying(RecurrenceInvalidException.class, e -> {
                        assertThat(e.getField()).isEqualTo(RecurrenceField.UNTIL_DATE);
                        assertThat(e.getCode()).isEqualTo(RecurrenceInvalidException.BEFORE_DTSTART);
                    });
        }

        private static RruleSubset untilRule(LocalDate untilDate) {
            Instant until = ZonedDateTime.of(untilDate, LocalTime.of(23, 59, 59), NEW_YORK)
                    .toInstant();
            return new RruleSubset(1, Set.of(), until, null);
        }

        private void assertThatStructuredFails(
                RruleSubset rule, RecurrenceField untilField, RecurrenceField expectedField, String expectedCode) {
            assertThatThrownBy(() -> validator.validate(rule, DTSTART, NEW_YORK, untilField))
                    .isInstanceOfSatisfying(RecurrenceInvalidException.class, e -> {
                        assertThat(e.getField()).isEqualTo(expectedField);
                        assertThat(e.getCode()).isEqualTo(expectedCode);
                    });
        }
    }
}
