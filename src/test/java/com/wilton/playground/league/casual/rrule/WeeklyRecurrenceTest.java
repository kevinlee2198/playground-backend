package com.wilton.playground.league.casual.rrule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class WeeklyRecurrenceTest {

    private static final LocalDate TUESDAY = LocalDate.of(2026, 1, 6);

    private final RruleValidator validator = new RruleValidator();

    @Test
    void effectiveDays_areTheListedDays() {
        assertThat(new WeeklyRecurrence(2, Set.of(DayOfWeek.FRIDAY), null, null).effectiveDays(TUESDAY))
                .containsExactly(DayOfWeek.FRIDAY);
    }

    @Test
    void effectiveDays_noneListed_areTheWeekdayOfDtstart() {
        assertThat(new WeeklyRecurrence(1, Set.of(), null, 30).effectiveDays(TUESDAY))
                .containsExactly(DayOfWeek.TUESDAY);
    }

    @Test
    void nullByDay_isEmpty() {
        assertThat(new WeeklyRecurrence(1, null, null, null).byDay()).isEmpty();
    }

    static Stream<WeeklyRecurrence> rules() {
        return Stream.of(
                new WeeklyRecurrence(1, Set.of(), null, null),
                new WeeklyRecurrence(2, Set.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), null, null),
                new WeeklyRecurrence(1, Set.of(), null, 260),
                new WeeklyRecurrence(1, Set.of(DayOfWeek.SUNDAY), LocalDate.of(2026, 3, 8), null));
    }

    @ParameterizedTest
    @MethodSource("rules")
    void toRrule_roundTripsThroughParse(WeeklyRecurrence rule) {
        assertThat(validator.parse(rule.toRrule())).isEqualTo(rule);
    }

    @Test
    void toRrule_listsDaysMondayFirstAndWritesUntilAsTheEndOfTheLastDayWithoutAZone() {
        WeeklyRecurrence rule = new WeeklyRecurrence(
                2, Set.of(DayOfWeek.SUNDAY, DayOfWeek.WEDNESDAY, DayOfWeek.MONDAY), LocalDate.of(2026, 12, 31), null);

        assertThat(rule.toRrule()).isEqualTo("FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE,SU;UNTIL=20261231T235959");
    }

    @Test
    void toRrule_untilAndCountTogether_throws() {
        WeeklyRecurrence rule = new WeeklyRecurrence(1, Set.of(), LocalDate.of(2026, 11, 1), 12);

        assertThatThrownBy(rule::toRrule)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("UNTIL and COUNT");
    }

    @Test
    void toRrule_writesCount() {
        assertThat(new WeeklyRecurrence(1, Set.of(), null, 12).toRrule()).isEqualTo("FREQ=WEEKLY;INTERVAL=1;COUNT=12");
    }
}
