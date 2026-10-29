package com.wilton.playground.league.casual.rrule;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class WeeklyRecurrencesTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final ZonedDateTime DTSTART = ZonedDateTime.parse("2026-01-06T18:00:00-05:00[America/New_York]");

    @Nested
    class UntilDateConversion {

        @Test
        void untilDate_dstSpringForward_convertsToEndOfLocalDay() {
            WeeklyRecurrence recurrence = new WeeklyRecurrence(1, Set.of(), LocalDate.parse("2026-03-08"), null);

            RruleSubset subset = WeeklyRecurrences.toSubset(recurrence, NEW_YORK);

            assertThat(subset.until()).isEqualTo(Instant.parse("2026-03-09T03:59:59Z"));
            assertThat(WeeklyRecurrences.fromSubset(subset, DTSTART).untilDate())
                    .isEqualTo(LocalDate.parse("2026-03-08"));
        }

        @Test
        void untilDate_dstFallBack_convertsToEndOfLocalDay() {
            WeeklyRecurrence recurrence = new WeeklyRecurrence(1, Set.of(), LocalDate.parse("2026-11-01"), null);

            RruleSubset subset = WeeklyRecurrences.toSubset(recurrence, NEW_YORK);

            assertThat(subset.until()).isEqualTo(Instant.parse("2026-11-02T04:59:59Z"));
            assertThat(WeeklyRecurrences.fromSubset(subset, DTSTART).untilDate())
                    .isEqualTo(LocalDate.parse("2026-11-01"));
        }

        @Test
        void noUntilDate_mapsToNoUntil() {
            WeeklyRecurrence recurrence = new WeeklyRecurrence(1, Set.of(), null, null);

            assertThat(WeeklyRecurrences.toSubset(recurrence, NEW_YORK).until()).isNull();
            assertThat(WeeklyRecurrences.fromSubset(new RruleSubset(1, Set.of(), null, null), DTSTART)
                            .untilDate())
                    .isNull();
        }
    }

    @Nested
    class FieldMapping {

        @Test
        void toSubset_copiesIntervalByDayAndCount() {
            WeeklyRecurrence recurrence =
                    new WeeklyRecurrence(2, Set.of(DayOfWeek.MONDAY, DayOfWeek.THURSDAY), null, 12);

            RruleSubset subset = WeeklyRecurrences.toSubset(recurrence, NEW_YORK);

            assertThat(subset).isEqualTo(new RruleSubset(2, Set.of(DayOfWeek.MONDAY, DayOfWeek.THURSDAY), null, 12));
        }

        @Test
        void fromSubset_keepsExplicitByDayIntervalAndCount() {
            RruleSubset subset = new RruleSubset(2, Set.of(DayOfWeek.FRIDAY), null, 30);

            WeeklyRecurrence recurrence = WeeklyRecurrences.fromSubset(subset, DTSTART);

            assertThat(recurrence).isEqualTo(new WeeklyRecurrence(2, Set.of(DayOfWeek.FRIDAY), null, 30));
        }

        @Test
        void fromSubset_emptyByDay_reportsDtstartWeekday() {
            // Tuesday 21:00 in New York is already Wednesday 02:00 in UTC.
            ZonedDateTime dtstart = ZonedDateTime.parse("2026-01-06T21:00:00-05:00[America/New_York]");

            WeeklyRecurrence recurrence =
                    WeeklyRecurrences.fromSubset(new RruleSubset(1, Set.of(), null, null), dtstart);

            assertThat(recurrence.byDay()).containsExactly(DayOfWeek.TUESDAY);
        }

        @Test
        void nullByDay_isEmpty() {
            assertThat(new WeeklyRecurrence(1, null, null, null).byDay()).isEmpty();
        }
    }
}
