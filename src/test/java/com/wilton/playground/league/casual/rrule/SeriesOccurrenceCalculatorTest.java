package com.wilton.playground.league.casual.rrule;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.league.casual.domain.GameSeries;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class SeriesOccurrenceCalculatorTest {

    private static final String NEW_YORK = "America/New_York";

    private final SeriesOccurrenceCalculator calculator =
            new SeriesOccurrenceCalculator(new RruleValidator(), new WeeklyRruleExpander());

    private static GameSeries tuesdaysAtSeven() {
        GameSeries series = new GameSeries();
        series.setId(1L);
        series.setRrule("FREQ=WEEKLY;BYDAY=TU");
        series.setDtstart(LocalDateTime.parse("2026-01-06T19:00"));
        series.setDurationMinutes(90);
        return series;
    }

    @Nested
    class Starts {

        @Test
        void clockTimeIsKeptWhenTheClocksChange_andTheMomentMoves() {
            assertThat(calculator.startInstant(tuesdaysAtSeven(), NEW_YORK, LocalDate.of(2026, 10, 27)))
                    .isEqualTo(Instant.parse("2026-10-27T23:00:00Z"));
            assertThat(calculator.startInstant(tuesdaysAtSeven(), NEW_YORK, LocalDate.of(2026, 11, 3)))
                    .isEqualTo(Instant.parse("2026-11-04T00:00:00Z"));
        }

        @Test
        void clockTimeIsReadInTheGivenTimeZone() {
            assertThat(calculator.startInstant(tuesdaysAtSeven(), "Asia/Tokyo", LocalDate.of(2026, 10, 27)))
                    .isEqualTo(Instant.parse("2026-10-27T10:00:00Z"));
        }

        @Test
        void startInTheHourThatIsSkipped_movesForwardOnThatDayOnly() {
            GameSeries series = tuesdaysAtSeven();
            series.setDtstart(LocalDateTime.parse("2026-03-01T02:30"));

            assertThat(calculator.startInstant(series, NEW_YORK, LocalDate.of(2026, 3, 8)))
                    .isEqualTo(Instant.parse("2026-03-08T07:30:00Z"));
            assertThat(calculator.startInstant(series, NEW_YORK, LocalDate.of(2026, 3, 15)))
                    .isEqualTo(Instant.parse("2026-03-15T06:30:00Z"));
        }

        @Test
        void startInTheHourThatComesTwice_isTheFirst() {
            GameSeries series = tuesdaysAtSeven();
            series.setDtstart(LocalDateTime.parse("2026-10-25T01:30"));

            assertThat(calculator.startInstant(series, NEW_YORK, LocalDate.of(2026, 11, 1)))
                    .isEqualTo(Instant.parse("2026-11-01T05:30:00Z"));
        }

        @Test
        void localStart_isTheOccurrenceDateAtTheClockTimeOfTheSeries() {
            assertThat(calculator.localStart(tuesdaysAtSeven(), LocalDate.of(2026, 11, 3)))
                    .isEqualTo(LocalDateTime.parse("2026-11-03T19:00"));
        }

        @Test
        void endInstant_isStartPlusDuration() {
            assertThat(calculator.endInstant(tuesdaysAtSeven(), NEW_YORK, LocalDate.of(2026, 3, 10)))
                    .isEqualTo(Instant.parse("2026-03-11T00:30:00Z"));
        }
    }

    @Nested
    class OccurrenceDates {

        @Test
        void expandsTheRuleFromTheDayOfDtstart() {
            assertThat(calculator.occurrenceDates(
                            tuesdaysAtSeven(), LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 21)))
                    .containsExactly(LocalDate.of(2026, 1, 6), LocalDate.of(2026, 1, 13), LocalDate.of(2026, 1, 20));
        }

        @Test
        void isOccurrence_trueOnlyForGenuineOccurrences() {
            assertThat(calculator.isOccurrence(tuesdaysAtSeven(), LocalDate.of(2026, 1, 13)))
                    .isTrue();
            assertThat(calculator.isOccurrence(tuesdaysAtSeven(), LocalDate.of(2026, 1, 14)))
                    .isFalse();
        }

        @Test
        void isOccurrence_falsePastCount_anchoredAtDtstart() {
            GameSeries series = tuesdaysAtSeven();
            series.setRrule("FREQ=WEEKLY;BYDAY=TU;COUNT=2");

            assertThat(calculator.isOccurrence(series, LocalDate.of(2026, 1, 13)))
                    .isTrue();
            assertThat(calculator.isOccurrence(series, LocalDate.of(2026, 1, 20)))
                    .isFalse();
        }

        @Test
        void untilDateOnFiveYearBoundary_storedRule_expandsWithoutThrowing() {
            GameSeries series = tuesdaysAtSeven();
            WeeklyRecurrence recurrence = new WeeklyRecurrence(
                    1, Set.of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY), LocalDate.of(2031, 1, 6), null);
            series.setRrule(recurrence.toRrule());

            assertThat(calculator.occurrenceDates(series, LocalDate.of(2030, 12, 30), LocalDate.of(2031, 1, 13)))
                    .containsExactly(LocalDate.of(2030, 12, 30), LocalDate.of(2030, 12, 31), LocalDate.of(2031, 1, 6));
        }
    }
}
