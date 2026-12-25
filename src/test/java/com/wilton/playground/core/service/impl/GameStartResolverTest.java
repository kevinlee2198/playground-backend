package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.core.exception.GameSettingNotAllowedException;
import com.wilton.playground.core.exception.LoggedGameInputException;
import com.wilton.playground.core.service.dto.GameStart;
import com.wilton.playground.core.service.impl.GameStartResolver.ResolvedStart;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class GameStartResolverTest {

    private static final String CHICAGO = "America/Chicago";
    private static final Instant NOW = Instant.parse("2026-11-21T18:00:00Z");
    private static final Clock CLOCK = clockAt(NOW);
    private static final LocalDate NOV_21 = LocalDate.of(2026, 11, 21);
    private static final LocalDate NOV_22 = LocalDate.of(2026, 11, 22);

    private static Clock clockAt(Instant instant) {
        return Clock.fixed(instant, ZoneOffset.UTC);
    }

    private static void assertInvalid(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(LoggedGameInputException.class);
    }

    private static void assertTimeZoneRefused(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(GameSettingNotAllowedException.class);
    }

    @Nested
    class DateOnly {

        @Test
        void dateOnly_today_inChicago_startsAtLocalMidnight() {
            ResolvedStart resolved = GameStartResolver.resolve(new GameStart(NOV_21, null, CHICAGO), CLOCK);

            assertThat(resolved.startDay()).isEqualTo(NOV_21);
            assertThat(resolved.startDate()).isEqualTo(Instant.parse("2026-11-21T06:00:00Z"));
        }

        @Test
        void dateOnly_todayInKiritimati_justAfterLocalMidnight_isAccepted() {
            Clock clock = clockAt(Instant.parse("2026-11-20T10:30:00Z"));

            ResolvedStart resolved =
                    GameStartResolver.resolve(new GameStart(NOV_21, null, "Pacific/Kiritimati"), clock);

            assertThat(resolved.startDay()).isEqualTo(NOV_21);
            assertThat(resolved.startDate()).isEqualTo(Instant.parse("2026-11-20T10:00:00Z"));
        }

        @Test
        void dateOnly_inPagoPago_minus11_startDateIsWithinTheCheckWindow() {
            ResolvedStart resolved = GameStartResolver.resolve(new GameStart(NOV_21, null, "Pacific/Pago_Pago"), CLOCK);

            assertThat(resolved.startDay()).isEqualTo(NOV_21);
            assertThat(resolved.startDate()).isEqualTo(Instant.parse("2026-11-21T11:00:00Z"));
            assertThat(resolved.startDate()).isBetween(windowStart(NOV_21), windowEnd(NOV_21));
        }

        @Test
        void dateOnly_dstGapAtMidnight_usesTheFirstValidInstant() {
            LocalDate springForward = LocalDate.of(2026, 9, 6);

            ResolvedStart resolved =
                    GameStartResolver.resolve(new GameStart(springForward, null, "America/Santiago"), CLOCK);

            assertThat(resolved.startDay()).isEqualTo(springForward);
            assertThat(resolved.startDate()).isEqualTo(Instant.parse("2026-09-06T04:00:00Z"));
        }

        @Test
        void tomorrowInTheZone_isInput_evenIfTodayInUtc() {
            Clock clock = clockAt(Instant.parse("2026-11-22T02:00:00Z"));

            assertInvalid(() -> GameStartResolver.resolve(new GameStart(NOV_22, null, CHICAGO), clock));
        }

        @Test
        void exactlyTwoYearsAgo_isAccepted() {
            LocalDate twoYearsAgo = LocalDate.of(2024, 11, 21);

            ResolvedStart resolved = GameStartResolver.resolve(new GameStart(twoYearsAgo, null, CHICAGO), CLOCK);

            assertThat(resolved.startDay()).isEqualTo(twoYearsAgo);
        }

        @Test
        void twoYearsAndOneDayAgo_isInput() {
            assertInvalid(
                    () -> GameStartResolver.resolve(new GameStart(LocalDate.of(2024, 11, 20), null, CHICAGO), CLOCK));
        }

        @Test
        void everyRegionZone_dateOnlyStart_isInsideTheCheckWindow() {
            List<String> outside = new ArrayList<>();
            for (String id : ZoneId.getAvailableZoneIds()) {
                LocalDate today = LocalDate.now(CLOCK.withZone(ZoneId.of(id)));
                for (LocalDate date : List.of(today, today.minusYears(2))) {
                    Instant startDate = GameStartResolver.resolve(new GameStart(date, null, id), CLOCK)
                            .startDate();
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
        void timed_startDateIsAt_startDayNull() {
            Instant at = Instant.parse("2026-11-21T15:00:00Z");

            ResolvedStart resolved = GameStartResolver.resolve(new GameStart(NOV_21, at, CHICAGO), CLOCK);

            assertThat(resolved.startDate()).isEqualTo(at);
            assertThat(resolved.startDay()).isNull();
        }

        @Test
        void at_onTheNextDayInTheZone_isInput() {
            Clock clock = clockAt(Instant.parse("2026-11-22T18:00:00Z"));
            Instant nov22At0030Chicago = Instant.parse("2026-11-22T06:30:00Z");

            assertInvalid(() -> GameStartResolver.resolve(new GameStart(NOV_21, nov22At0030Chicago, CHICAGO), clock));
        }

        @Test
        void at_lateEveningInTheZone_isOnThatLocalDate_accepted() {
            Clock clock = clockAt(Instant.parse("2026-11-22T18:00:00Z"));
            Instant nov21At2330Chicago = Instant.parse("2026-11-22T05:30:00Z");

            ResolvedStart resolved =
                    GameStartResolver.resolve(new GameStart(NOV_21, nov21At2330Chicago, CHICAGO), clock);

            assertThat(resolved.startDate()).isEqualTo(nov21At2330Chicago);
            assertThat(resolved.startDay()).isNull();
        }

        @Test
        void at_60sAheadOfServer_isAccepted() {
            Instant at = NOW.plusSeconds(60);

            ResolvedStart resolved = GameStartResolver.resolve(new GameStart(NOV_21, at, CHICAGO), CLOCK);

            assertThat(resolved.startDate()).isEqualTo(at);
        }

        @Test
        void at_61sAheadOfServer_isInput() {
            assertInvalid(() -> GameStartResolver.resolve(new GameStart(NOV_21, NOW.plusSeconds(61), CHICAGO), CLOCK));
        }

        @Test
        void at_maxParsableYear_inKiritimati_isInput() {
            Instant at = Instant.parse("+999999999-12-31T23:59:59Z");

            assertInvalid(() -> GameStartResolver.resolve(new GameStart(NOV_21, at, "Pacific/Kiritimati"), CLOCK));
        }

        @Test
        void at_minParsableYear_inEtcGmtPlus12_isInput() {
            Instant at = Instant.parse("-999999999-01-01T00:00:00Z");

            assertInvalid(() -> GameStartResolver.resolve(new GameStart(NOV_21, at, "Etc/GMT+12"), CLOCK));
        }

        @Test
        void at_instantMaxAndMin_isInput() {
            for (Instant at : List.of(Instant.MAX, Instant.MIN)) {
                assertInvalid(() -> GameStartResolver.resolve(new GameStart(NOV_21, at, CHICAGO), CLOCK));
            }
        }

        @Test
        void at_firstInstantOfTheUtcDayBefore_isInput() {
            Instant at = Instant.parse("2026-11-20T00:00:00Z");

            assertInvalid(() -> GameStartResolver.resolve(new GameStart(NOV_21, at, "Pacific/Kiritimati"), CLOCK));
        }

        @Test
        void at_lastInstantOfTheUtcDayAfter_isInput() {
            Instant at = Instant.parse("2026-11-22T23:59:59.999999999Z");

            assertInvalid(() -> GameStartResolver.resolve(new GameStart(NOV_21, at, "Etc/GMT+12"), CLOCK));
        }

        @Test
        void at_localMidnightInKiritimati_onTheUtcDayBefore_isAccepted() {
            Instant nov21At0000Kiritimati = Instant.parse("2026-11-20T10:00:00Z");

            ResolvedStart resolved = GameStartResolver.resolve(
                    new GameStart(NOV_21, nov21At0000Kiritimati, "Pacific/Kiritimati"), CLOCK);

            assertThat(resolved.startDate()).isEqualTo(nov21At0000Kiritimati);
        }

        @Test
        void at_lastSecondOfTheDayInEtcGmtPlus12_onTheUtcDayAfter_isAccepted() {
            Clock clock = clockAt(Instant.parse("2026-11-22T18:00:00Z"));
            Instant nov21At2359Minus12 = Instant.parse("2026-11-22T11:59:59Z");

            ResolvedStart resolved =
                    GameStartResolver.resolve(new GameStart(NOV_21, nov21At2359Minus12, "Etc/GMT+12"), clock);

            assertThat(resolved.startDate()).isEqualTo(nov21At2359Minus12);
        }
    }

    @Nested
    class TimeZone {

        @Test
        void unknownZone_isRefused_beforeAnyDateRule() {
            assertTimeZoneRefused(
                    () -> GameStartResolver.resolve(new GameStart(LocalDate.of(2027, 1, 1), null, "Mars/Base"), CLOCK));
        }

        @Test
        void fixedOffsetPlus18_isRefused() {
            assertTimeZoneRefused(() -> GameStartResolver.resolve(new GameStart(NOV_21, null, "+18:00"), CLOCK));
        }

        @Test
        void utcMinus13_andGmtPlus15_areRefused() {
            assertTimeZoneRefused(() -> GameStartResolver.resolve(new GameStart(NOV_21, null, "UTC-13"), CLOCK));
            assertTimeZoneRefused(() -> GameStartResolver.resolve(new GameStart(NOV_21, null, "GMT+15"), CLOCK));
        }
    }
}
