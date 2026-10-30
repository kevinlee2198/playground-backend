package com.wilton.playground.league.casual.rrule;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.league.casual.domain.GameSeries;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class SeriesOccurrenceCalculatorTest {

    private static final String NEW_YORK = "America/New_York";

    private final SeriesOccurrenceCalculator calculator =
            new SeriesOccurrenceCalculator(new RruleValidator(), new WeeklyRruleExpander());

    /** Tuesdays 18:00 New York wall-clock, anchored in winter (EST, UTC-5). */
    private static GameSeries tuesdayEveningSeries() {
        GameSeries series = new GameSeries();
        series.setId(1L);
        series.setRrule("FREQ=WEEKLY;BYDAY=TU");
        series.setDtstart(Instant.parse("2026-01-06T23:00:00Z"));
        series.setDurationMinutes(90);
        return series;
    }

    @Nested
    class StartAndEndInstants {

        @Test
        void winterOccurrence_isEighteenHundredEst() {
            assertThat(calculator.startInstant(tuesdayEveningSeries(), NEW_YORK, LocalDate.of(2026, 1, 13)))
                    .isEqualTo(Instant.parse("2026-01-13T23:00:00Z"));
        }

        @Test
        void afterSpringForward_wallClockPreserved_isEighteenHundredEdt() {
            assertThat(calculator.startInstant(tuesdayEveningSeries(), NEW_YORK, LocalDate.of(2026, 3, 10)))
                    .isEqualTo(Instant.parse("2026-03-10T22:00:00Z"));
        }

        @Test
        void afterFallBack_wallClockPreserved_isEighteenHundredEst() {
            assertThat(calculator.startInstant(tuesdayEveningSeries(), NEW_YORK, LocalDate.of(2026, 11, 3)))
                    .isEqualTo(Instant.parse("2026-11-03T23:00:00Z"));
        }

        @Test
        void endInstant_isStartPlusDuration() {
            assertThat(calculator.endInstant(tuesdayEveningSeries(), NEW_YORK, LocalDate.of(2026, 3, 10)))
                    .isEqualTo(Instant.parse("2026-03-10T23:30:00Z"));
        }
    }

    @Nested
    class OccurrenceDates {

        @Test
        void expandsInTheGroupTimezone() {
            assertThat(calculator.occurrenceDates(
                            tuesdayEveningSeries(), NEW_YORK, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 21)))
                    .containsExactly(LocalDate.of(2026, 1, 6), LocalDate.of(2026, 1, 13), LocalDate.of(2026, 1, 20));
        }

        @Test
        void lateEveningDtstart_usesGroupLocalDateNotUtcDate() {
            // 22:00 Tuesday in New York is 03:00 Wednesday UTC: occurrences fall on Tuesdays.
            GameSeries series = tuesdayEveningSeries();
            series.setRrule("FREQ=WEEKLY");
            series.setDtstart(Instant.parse("2026-01-07T03:00:00Z"));

            assertThat(calculator.occurrenceDates(
                            series, NEW_YORK, LocalDate.of(2026, 1, 13), LocalDate.of(2026, 1, 14)))
                    .containsExactly(LocalDate.of(2026, 1, 13));
        }

        @Test
        void isOccurrence_trueOnlyForGenuineOccurrences() {
            GameSeries series = tuesdayEveningSeries();
            assertThat(calculator.isOccurrence(series, NEW_YORK, LocalDate.of(2026, 1, 13)))
                    .isTrue();
            assertThat(calculator.isOccurrence(series, NEW_YORK, LocalDate.of(2026, 1, 14)))
                    .isFalse();
        }

        @Test
        void isOccurrence_falsePastCount_anchoredAtDtstart() {
            GameSeries series = tuesdayEveningSeries();
            series.setRrule("FREQ=WEEKLY;BYDAY=TU;COUNT=2");

            assertThat(calculator.isOccurrence(series, NEW_YORK, LocalDate.of(2026, 1, 13)))
                    .isTrue();
            assertThat(calculator.isOccurrence(series, NEW_YORK, LocalDate.of(2026, 1, 20)))
                    .isFalse();
        }

        @Test
        void untilDateOnFiveYearBoundary_storedRule_expandsWithoutThrowing() {
            // dtstart's local date is 2026-01-06; the last allowed untilDate is 2031-01-06 (a Monday),
            // stored as 23:59:59 New York — later than the instant dtstart + 5 years.
            GameSeries series = tuesdayEveningSeries();
            WeeklyRecurrence recurrence = new WeeklyRecurrence(
                    1, Set.of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY), LocalDate.of(2031, 1, 6), null);
            series.setRrule(
                    WeeklyRecurrences.toSubset(recurrence, ZoneId.of(NEW_YORK)).toRrule());

            assertThat(calculator.occurrenceDates(
                            series, NEW_YORK, LocalDate.of(2030, 12, 30), LocalDate.of(2031, 1, 13)))
                    .containsExactly(LocalDate.of(2030, 12, 30), LocalDate.of(2030, 12, 31), LocalDate.of(2031, 1, 6));
        }
    }
}
