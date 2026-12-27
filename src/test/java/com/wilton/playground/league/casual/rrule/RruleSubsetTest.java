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

class RruleSubsetTest {

    private final RruleValidator validator = new RruleValidator();

    static Stream<RruleSubset> rules() {
        return Stream.of(
                new RruleSubset(1, Set.of(), null, null),
                new RruleSubset(2, Set.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), null, null),
                new RruleSubset(1, Set.of(), null, 260),
                new RruleSubset(1, Set.of(DayOfWeek.SUNDAY), LocalDate.of(2026, 3, 8), null));
    }

    @ParameterizedTest
    @MethodSource("rules")
    void toRrule_roundTripsThroughParse(RruleSubset rule) {
        assertThat(validator.parse(rule.toRrule())).isEqualTo(rule);
    }

    @Test
    void toRrule_listsDaysMondayFirstAndWritesUntilAsTheEndOfTheLastDayWithoutAZone() {
        RruleSubset rule = new RruleSubset(
                2, Set.of(DayOfWeek.SUNDAY, DayOfWeek.WEDNESDAY, DayOfWeek.MONDAY), LocalDate.of(2026, 12, 31), null);

        assertThat(rule.toRrule()).isEqualTo("FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE,SU;UNTIL=20261231T235959");
    }

    @Test
    void toRrule_untilAndCountTogether_throws() {
        RruleSubset rule = new RruleSubset(1, Set.of(), LocalDate.of(2026, 11, 1), 12);

        assertThatThrownBy(rule::toRrule)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("UNTIL and COUNT");
    }

    @Test
    void toRrule_writesCount() {
        assertThat(new RruleSubset(1, Set.of(), null, 12).toRrule()).isEqualTo("FREQ=WEEKLY;INTERVAL=1;COUNT=12");
    }
}
