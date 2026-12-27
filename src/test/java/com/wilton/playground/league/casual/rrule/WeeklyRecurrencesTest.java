package com.wilton.playground.league.casual.rrule;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Set;
import org.junit.jupiter.api.Test;

class WeeklyRecurrencesTest {

    private static final LocalDate TUESDAY = LocalDate.of(2026, 1, 6);

    @Test
    void toSubset_copiesIntervalByDayAndLastDay() {
        LocalDate lastDay = LocalDate.of(2026, 3, 8);
        WeeklyRecurrence recurrence =
                new WeeklyRecurrence(2, Set.of(DayOfWeek.MONDAY, DayOfWeek.THURSDAY), lastDay, null);

        assertThat(WeeklyRecurrences.toSubset(recurrence))
                .isEqualTo(new RruleSubset(2, Set.of(DayOfWeek.MONDAY, DayOfWeek.THURSDAY), lastDay, null));
    }

    @Test
    void toSubset_copiesCount() {
        assertThat(WeeklyRecurrences.toSubset(new WeeklyRecurrence(1, Set.of(), null, 12)))
                .isEqualTo(new RruleSubset(1, Set.of(), null, 12));
    }

    @Test
    void fromSubset_keepsExplicitByDayIntervalAndLastDay() {
        LocalDate lastDay = LocalDate.of(2026, 11, 1);
        RruleSubset subset = new RruleSubset(2, Set.of(DayOfWeek.FRIDAY), lastDay, null);

        assertThat(WeeklyRecurrences.fromSubset(subset, TUESDAY))
                .isEqualTo(new WeeklyRecurrence(2, Set.of(DayOfWeek.FRIDAY), lastDay, null));
    }

    @Test
    void fromSubset_emptyByDay_reportsDtstartWeekday_andKeepsCount() {
        assertThat(WeeklyRecurrences.fromSubset(new RruleSubset(1, Set.of(), null, 30), TUESDAY))
                .isEqualTo(new WeeklyRecurrence(1, Set.of(DayOfWeek.TUESDAY), null, 30));
    }

    @Test
    void nullByDay_isEmpty() {
        assertThat(new WeeklyRecurrence(1, null, null, null).byDay()).isEmpty();
    }
}
