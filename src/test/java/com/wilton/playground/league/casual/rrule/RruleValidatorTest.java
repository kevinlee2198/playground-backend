package com.wilton.playground.league.casual.rrule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.league.exception.RRuleInvalidException;
import java.time.DayOfWeek;
import java.time.Instant;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class RruleValidatorTest {

    private static final Instant DTSTART = Instant.parse("2025-01-08T15:00:00Z");

    private final RruleValidator validator = new RruleValidator();

    @Nested
    class AcceptedRules {

        @Test
        void minimalWeeklyRuleDefaultsIntervalAndByDays() {
            RruleSubset subset = validator.validate("FREQ=WEEKLY", DTSTART);

            assertThat(subset.interval()).isEqualTo(1);
            assertThat(subset.byDays()).isEmpty();
            assertThat(subset.until()).isNull();
            assertThat(subset.count()).isNull();
        }

        @Test
        void parsesIntervalByDayAndCount() {
            RruleSubset subset = validator.validate("FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,FR;COUNT=10", DTSTART);

            assertThat(subset.interval()).isEqualTo(2);
            assertThat(subset.byDays()).containsExactlyInAnyOrder(DayOfWeek.MONDAY, DayOfWeek.FRIDAY);
            assertThat(subset.count()).isEqualTo(10);
            assertThat(subset.until()).isNull();
        }

        @Test
        void parsesUntilAsUtcInstant() {
            RruleSubset subset = validator.validate("FREQ=WEEKLY;UNTIL=20250630T120000Z", DTSTART);

            assertThat(subset.until()).isEqualTo(Instant.parse("2025-06-30T12:00:00Z"));
        }

        @Test
        void untilExactlyFiveYearsAfterDtstartIsAccepted() {
            RruleSubset subset = validator.validate("FREQ=WEEKLY;UNTIL=20300108T150000Z", DTSTART);

            assertThat(subset.until()).isEqualTo(Instant.parse("2030-01-08T15:00:00Z"));
        }

        @Test
        void countAtUpperBoundIsAccepted() {
            RruleSubset subset = validator.validate("FREQ=WEEKLY;COUNT=260", DTSTART);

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
        void rejectsUntilBeyondFiveYears() {
            assertThatValidationFails("FREQ=WEEKLY;UNTIL=20300108T150001Z", "within 5 years");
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
            assertThatThrownBy(() -> validator.validate("  ", DTSTART))
                    .isInstanceOf(RRuleInvalidException.class)
                    .hasMessageContaining("must not be blank");
        }

        @Test
        void rejectsNullRule() {
            assertThatThrownBy(() -> validator.validate(null, DTSTART))
                    .isInstanceOf(RRuleInvalidException.class)
                    .hasMessageContaining("must not be blank");
        }

        private void assertThatValidationFails(String rrule, String expectedReason) {
            assertThatThrownBy(() -> validator.validate(rrule, DTSTART))
                    .isInstanceOf(RRuleInvalidException.class)
                    .hasMessageContaining(expectedReason);
        }
    }
}
