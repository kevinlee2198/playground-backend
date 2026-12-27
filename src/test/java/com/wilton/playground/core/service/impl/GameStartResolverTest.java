package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.core.service.dto.GameStart;
import com.wilton.playground.core.service.impl.GameStartResolver.ResolvedStart;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class GameStartResolverTest {

    private static final String DEVICE_ZONE = "UTC";
    private static final String CHICAGO = "America/Chicago";
    private static final Instant NOW = Instant.parse("2026-11-21T18:00:00Z");
    private static final Clock CLOCK = clockAt(NOW);
    private static final LocalDate NOV_21 = LocalDate.of(2026, 11, 21);
    private static final LocalDate NOV_22 = LocalDate.of(2026, 11, 22);

    private static Clock clockAt(Instant instant) {
        return Clock.fixed(instant, ZoneOffset.UTC);
    }

    private static ResolvedStart resolveDay(LocalDate date, String placeZone, Clock clock) {
        return GameStartResolver.resolve(new GameStart(date, null, DEVICE_ZONE), placeZone, clock);
    }

    private static ResolvedStart resolveAt(LocalDateTime at, String placeZone, Clock clock) {
        return GameStartResolver.resolve(new GameStart(at.toLocalDate(), at, DEVICE_ZONE), placeZone, clock);
    }

    private static void assertInvalid(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(InputNotAcceptedException.class);
    }

    @Nested
    class DateOnly {

        @Test
        void dateOnly_today_inChicago_startsAtLocalMidnight() {
            ResolvedStart resolved = resolveDay(NOV_21, CHICAGO, CLOCK);

            assertThat(resolved.startDay()).isEqualTo(NOV_21);
            assertThat(resolved.startDate()).isEqualTo(Instant.parse("2026-11-21T06:00:00Z"));
        }

        @Test
        void dateOnly_todayAtThePlace_isAccepted_evenIfTomorrowOnTheDevice() {
            Clock clock = clockAt(Instant.parse("2026-11-20T10:30:00Z"));

            ResolvedStart resolved = resolveDay(NOV_21, "Pacific/Kiritimati", clock);

            assertThat(resolved.startDay()).isEqualTo(NOV_21);
            assertThat(resolved.startDate()).isEqualTo(Instant.parse("2026-11-20T10:00:00Z"));
        }

        @Test
        void dateOnly_inPagoPago_minus11_startDateIsWithinTheCheckWindow() {
            ResolvedStart resolved = resolveDay(NOV_21, "Pacific/Pago_Pago", CLOCK);

            assertThat(resolved.startDay()).isEqualTo(NOV_21);
            assertThat(resolved.startDate()).isEqualTo(Instant.parse("2026-11-21T11:00:00Z"));
            assertThat(resolved.startDate()).isBetween(windowStart(NOV_21), windowEnd(NOV_21));
        }

        @Test
        void dateOnly_dstGapAtMidnight_usesTheFirstValidInstant() {
            LocalDate springForward = LocalDate.of(2026, 9, 6);

            ResolvedStart resolved = resolveDay(springForward, "America/Santiago", CLOCK);

            assertThat(resolved.startDay()).isEqualTo(springForward);
            assertThat(resolved.startDate()).isEqualTo(Instant.parse("2026-09-06T04:00:00Z"));
        }

        @Test
        void tomorrowAtThePlace_isInput_evenIfTodayOnTheDevice() {
            Clock clock = clockAt(Instant.parse("2026-11-22T02:00:00Z"));

            assertInvalid(() -> resolveDay(NOV_22, CHICAGO, clock));
        }

        @Test
        void exactlyTwoYearsAgo_isAccepted() {
            LocalDate twoYearsAgo = LocalDate.of(2024, 11, 21);

            ResolvedStart resolved = resolveDay(twoYearsAgo, CHICAGO, CLOCK);

            assertThat(resolved.startDay()).isEqualTo(twoYearsAgo);
        }

        @Test
        void twoYearsAndOneDayAgo_isInput() {
            assertInvalid(() -> resolveDay(LocalDate.of(2024, 11, 20), CHICAGO, CLOCK));
        }

        @Test
        void everyRegionZone_dateOnlyStart_isInsideTheCheckWindow() {
            List<String> outside = new ArrayList<>();
            for (String id : ZoneId.getAvailableZoneIds()) {
                LocalDate today = LocalDate.now(CLOCK.withZone(ZoneId.of(id)));
                for (LocalDate date : List.of(today, today.minusYears(2))) {
                    Instant startDate = resolveDay(date, id, CLOCK).startDate();
                    if (startDate.isBefore(windowStart(date)) || startDate.isAfter(windowEnd(date))) {
                        outside.add(id + " " + date + " " + startDate);
                    }
                }
            }

            assertThat(outside).isEmpty();
        }

        private static Instant windowStart(LocalDate day) {
            return day.atStartOfDay(ZoneOffset.UTC).toInstant().minus(Duration.ofHours(14));
        }

        private static Instant windowEnd(LocalDate day) {
            return day.atStartOfDay(ZoneOffset.UTC).toInstant().plus(Duration.ofHours(12));
        }
    }

    @Nested
    class Timed {

        @Test
        void timed_startDateIsTheClockTimeAtThePlace_startDayNull() {
            ResolvedStart resolved = resolveAt(NOV_21.atTime(9, 0), CHICAGO, CLOCK);

            assertThat(resolved.startDate()).isEqualTo(Instant.parse("2026-11-21T15:00:00Z"));
            assertThat(resolved.startDay()).isNull();
        }

        @Test
        void at_onAnotherDayThanTheDate_isInput() {
            for (LocalDate otherDay : List.of(NOV_21.minusDays(2), NOV_21.minusDays(1))) {
                GameStart start = new GameStart(otherDay, NOV_21.atTime(9, 0), DEVICE_ZONE);

                assertInvalid(() -> GameStartResolver.resolve(start, CHICAGO, CLOCK));
            }
        }

        @Test
        void at_60sAheadOfServer_isAccepted() {
            ResolvedStart resolved = resolveAt(NOV_21.atTime(12, 1), CHICAGO, CLOCK);

            assertThat(resolved.startDate()).isEqualTo(NOW.plusSeconds(60));
        }

        @Test
        void at_61sAheadOfServer_isInput() {
            assertInvalid(() -> resolveAt(NOV_21.atTime(12, 1, 1), CHICAGO, CLOCK));
        }

        @Test
        void at_inTheHourThatIsSkipped_movesForwardByIt() {
            ResolvedStart resolved = resolveAt(LocalDateTime.parse("2026-03-08T02:30"), CHICAGO, CLOCK);

            assertThat(resolved.startDate()).isEqualTo(Instant.parse("2026-03-08T08:30:00Z"));
        }

        @Test
        void at_inTheHourThatComesTwice_isTheFirst() {
            ResolvedStart resolved = resolveAt(LocalDateTime.parse("2026-11-01T01:30"), CHICAGO, CLOCK);

            assertThat(resolved.startDate()).isEqualTo(Instant.parse("2026-11-01T06:30:00Z"));
        }

        @Test
        void at_nearMidnightFarFromUtc_isAccepted() {
            Clock clock = clockAt(Instant.parse("2026-11-22T18:00:00Z"));

            assertThat(resolveAt(NOV_21.atStartOfDay(), "Pacific/Kiritimati", clock)
                            .startDate())
                    .isEqualTo(Instant.parse("2026-11-20T10:00:00Z"));
            assertThat(resolveAt(NOV_21.atTime(23, 59, 59), "Etc/GMT+12", clock).startDate())
                    .isEqualTo(Instant.parse("2026-11-22T11:59:59Z"));
        }
    }
}
