package com.wilton.playground.league.casual.rrule;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class WeeklyRruleExpanderTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    private static final ZonedDateTime DTSTART = ZonedDateTime.of(2025, 1, 8, 10, 0, 0, 0, NEW_YORK);

    private final WeeklyRruleExpander expander = new WeeklyRruleExpander();

    private static RruleSubset weekly() {
        return new RruleSubset(1, Set.of(), null, null);
    }

    private static RruleSubset weeklyCount(int count) {
        return new RruleSubset(1, Set.of(), null, count);
    }

    private static RruleSubset weeklyUntil(String untilUtc) {
        return new RruleSubset(1, Set.of(), Instant.parse(untilUtc), null);
    }

    private static LocalDate date(int year, int month, int day) {
        return LocalDate.of(year, month, day);
    }

    @Nested
    class BasicExpansion {

        @Test
        void defaultsToDtstartWeekday() {
            List<LocalDate> occurrences = expander.expand(weekly(), DTSTART, date(2025, 1, 1), date(2025, 1, 31));

            assertThat(occurrences)
                    .containsExactly(date(2025, 1, 8), date(2025, 1, 15), date(2025, 1, 22), date(2025, 1, 29));
        }

        @Test
        void windowEntirelyBeforeDtstartIsEmpty() {
            assertThat(expander.expand(weekly(), DTSTART, date(2024, 12, 1), date(2025, 1, 7)))
                    .isEmpty();
        }

        @Test
        void windowBoundsAreInclusiveBothEnds() {
            assertThat(expander.expand(weekly(), DTSTART, date(2025, 1, 8), date(2025, 1, 8)))
                    .containsExactly(date(2025, 1, 8));
            assertThat(expander.expand(weekly(), DTSTART, date(2025, 1, 9), date(2025, 1, 22)))
                    .containsExactly(date(2025, 1, 15), date(2025, 1, 22));
        }

        @Test
        void invertedWindowIsEmpty() {
            assertThat(expander.expand(weekly(), DTSTART, date(2025, 2, 1), date(2025, 1, 1)))
                    .isEmpty();
        }

        @Test
        void byDayExpandsEachListedWeekday() {
            RruleSubset rule = new RruleSubset(1, Set.of(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), null, null);

            List<LocalDate> occurrences = expander.expand(rule, DTSTART, date(2025, 1, 8), date(2025, 1, 21));

            assertThat(occurrences)
                    .containsExactly(date(2025, 1, 10), date(2025, 1, 13), date(2025, 1, 17), date(2025, 1, 20));
        }
    }

    @Nested
    class IntervalTwo {

        @Test
        void skipsAlternateWeeksAnchoredOnDtstart() {
            RruleSubset rule = new RruleSubset(2, Set.of(), null, null);

            List<LocalDate> occurrences = expander.expand(rule, DTSTART, date(2025, 1, 1), date(2025, 2, 5));

            assertThat(occurrences).containsExactly(date(2025, 1, 8), date(2025, 1, 22), date(2025, 2, 5));
        }

        @Test
        void byDayFiresOnlyInParityWeeks_mondayStartWeeksLikeRfc5545() {
            RruleSubset rule = new RruleSubset(2, Set.of(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), null, null);

            List<LocalDate> occurrences = expander.expand(rule, DTSTART, date(2025, 1, 8), date(2025, 1, 28));

            assertThat(occurrences).containsExactly(date(2025, 1, 10), date(2025, 1, 20), date(2025, 1, 24));
        }

        @Test
        void sundayDtstart_belongsToTheWeekStartingTheMondayBefore() {
            ZonedDateTime sunday = ZonedDateTime.of(2025, 1, 12, 10, 0, 0, 0, NEW_YORK);
            RruleSubset rule = new RruleSubset(2, Set.of(DayOfWeek.MONDAY, DayOfWeek.SUNDAY), null, null);

            assertThat(expander.expand(rule, sunday, date(2025, 1, 12), date(2025, 1, 26)))
                    .containsExactly(date(2025, 1, 12), date(2025, 1, 20), date(2025, 1, 26));
        }

        @Test
        void fastForwardedFarWindowWithByDay_matchesWalkingFromDtstart() {
            RruleSubset rule = new RruleSubset(2, Set.of(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), null, null);
            LocalDate from = date(2026, 3, 4);
            LocalDate to = date(2026, 4, 1);

            List<LocalDate> fromDtstart = expander.expand(rule, DTSTART, DTSTART.toLocalDate(), to);
            List<LocalDate> expected =
                    fromDtstart.stream().filter(d -> !d.isBefore(from)).toList();
            assertThat(expected).isNotEmpty();

            assertThat(expander.expand(rule, DTSTART, from, to)).isEqualTo(expected);
        }

        @Test
        void fastForwardedFarWindowPreservesParity() {
            RruleSubset rule = new RruleSubset(2, Set.of(), null, null);
            LocalDate from = date(2026, 3, 1);
            LocalDate to = date(2026, 4, 1);

            List<LocalDate> expected = new ArrayList<>();
            for (LocalDate d = DTSTART.toLocalDate(); !d.isAfter(to); d = d.plusDays(14)) {
                if (!d.isBefore(from)) {
                    expected.add(d);
                }
            }
            assertThat(expected).isNotEmpty();

            assertThat(expander.expand(rule, DTSTART, from, to)).isEqualTo(expected);
        }
    }

    @Nested
    class CountAnchoring {

        @Test
        void countLimitsTotalOccurrences() {
            assertThat(expander.expand(weeklyCount(3), DTSTART, date(2025, 1, 1), date(2025, 3, 1)))
                    .containsExactly(date(2025, 1, 8), date(2025, 1, 15), date(2025, 1, 22));
        }

        @Test
        void countedMatchesBeforeWindowStillConsumeTheBudget() {
            List<LocalDate> occurrences =
                    expander.expand(weeklyCount(5), DTSTART, date(2025, 1, 20), date(2025, 2, 20));

            assertThat(occurrences).containsExactly(date(2025, 1, 22), date(2025, 1, 29), date(2025, 2, 5));
        }

        @Test
        void windowAfterCountExhaustionIsEmpty() {
            assertThat(expander.expand(weeklyCount(3), DTSTART, date(2025, 2, 1), date(2025, 3, 1)))
                    .isEmpty();
        }

        @Test
        void singleDayProbePastCountIsEmpty() {
            assertThat(expander.expand(weeklyCount(3), DTSTART, date(2025, 1, 29), date(2025, 1, 29)))
                    .isEmpty();
        }

        @Test
        void singleDayProbeOfLastCountedOccurrenceMatches() {
            assertThat(expander.expand(weeklyCount(3), DTSTART, date(2025, 1, 22), date(2025, 1, 22)))
                    .containsExactly(date(2025, 1, 22));
        }
    }

    @Nested
    class UntilAnchoring {

        @Test
        void untilIsInclusiveInGroupTimezone() {
            assertThat(expander.expand(
                            weeklyUntil("2025-01-22T15:00:00Z"), DTSTART, date(2025, 1, 1), date(2025, 3, 1)))
                    .containsExactly(date(2025, 1, 8), date(2025, 1, 15), date(2025, 1, 22));
        }

        @Test
        void untilConvertsToGroupTimezoneNotUtcDate() {
            assertThat(expander.expand(
                            weeklyUntil("2025-01-22T02:00:00Z"), DTSTART, date(2025, 1, 1), date(2025, 3, 1)))
                    .containsExactly(date(2025, 1, 8), date(2025, 1, 15));
        }

        @Test
        void singleDayProbePastUntilIsEmpty() {
            assertThat(expander.expand(
                            weeklyUntil("2025-01-22T15:00:00Z"), DTSTART, date(2025, 1, 29), date(2025, 1, 29)))
                    .isEmpty();
        }

        @Test
        void untilBoundaryAcrossSpringForward() {
            ZonedDateTime dtstart = ZonedDateTime.of(2025, 3, 2, 10, 0, 0, 0, NEW_YORK);

            assertThat(expander.expand(
                            weeklyUntil("2025-03-16T06:59:00Z"), dtstart, date(2025, 3, 1), date(2025, 4, 1)))
                    .containsExactly(date(2025, 3, 2), date(2025, 3, 9), date(2025, 3, 16));

            assertThat(expander.expand(
                            weeklyUntil("2025-03-16T03:59:00Z"), dtstart, date(2025, 3, 1), date(2025, 4, 1)))
                    .containsExactly(date(2025, 3, 2), date(2025, 3, 9));
        }

        @Test
        void untilBoundaryAcrossFallBack() {
            ZonedDateTime dtstart = ZonedDateTime.of(2025, 10, 26, 10, 0, 0, 0, NEW_YORK);

            assertThat(expander.expand(
                            weeklyUntil("2025-11-02T04:30:00Z"), dtstart, date(2025, 10, 1), date(2025, 12, 1)))
                    .containsExactly(date(2025, 10, 26), date(2025, 11, 2));

            assertThat(expander.expand(
                            weeklyUntil("2025-11-02T03:59:00Z"), dtstart, date(2025, 10, 1), date(2025, 12, 1)))
                    .containsExactly(date(2025, 10, 26));
        }
    }

    @Nested
    class Capping {

        @Test
        void truncatesToOneHundredOccurrencesAscending() {
            List<LocalDate> occurrences = expander.expand(weekly(), DTSTART, date(2025, 1, 8), date(2027, 12, 31));

            assertThat(occurrences).hasSize(WeeklyRruleExpander.MAX_OCCURRENCES_PER_CALL);
            assertThat(occurrences).isSorted();
            assertThat(occurrences.getFirst()).isEqualTo(date(2025, 1, 8));
            assertThat(occurrences.getLast()).isEqualTo(DTSTART.toLocalDate().plusWeeks(99));
        }
    }
}
