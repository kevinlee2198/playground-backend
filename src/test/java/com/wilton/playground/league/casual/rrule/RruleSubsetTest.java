package com.wilton.playground.league.casual.rrule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.DayOfWeek;
import java.time.Instant;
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
                new RruleSubset(1, Set.of(DayOfWeek.SUNDAY), Instant.parse("2026-03-09T03:59:59Z"), null));
    }

    @ParameterizedTest
    @MethodSource("rules")
    void toRrule_roundTripsThroughParse(RruleSubset rule) {
        assertThat(validator.parse(rule.toRrule())).isEqualTo(rule);
    }

    @Test
    void toRrule_listsDaysMondayFirstAndFormatsUntilInUtc() {
        RruleSubset rule = new RruleSubset(
                2,
                Set.of(DayOfWeek.SUNDAY, DayOfWeek.WEDNESDAY, DayOfWeek.MONDAY),
                Instant.parse("2026-11-02T04:59:59Z"),
                null);

        assertThat(rule.toRrule()).isEqualTo("FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE,SU;UNTIL=20261102T045959Z");
    }

    @Test
    void toRrule_untilAndCountTogether_throws() {
        RruleSubset rule = new RruleSubset(1, Set.of(), Instant.parse("2026-11-02T04:59:59Z"), 12);

        assertThatThrownBy(rule::toRrule)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("UNTIL and COUNT");
    }

    @Test
    void toRrule_writesCount() {
        assertThat(new RruleSubset(1, Set.of(), null, 12).toRrule()).isEqualTo("FREQ=WEEKLY;INTERVAL=1;COUNT=12");
    }
}
