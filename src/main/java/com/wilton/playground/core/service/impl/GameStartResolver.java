package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.exception.GameSettingNotAllowedException;
import com.wilton.playground.core.exception.LoggedGameInputException;
import com.wilton.playground.core.service.dto.GameStart;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

final class GameStartResolver {

    private static final int MAX_AGE_YEARS = 2;
    private static final Duration CLOCK_SKEW_ALLOWANCE = Duration.ofSeconds(60);
    private static final long SECONDS_PER_DAY = Duration.ofDays(1).toSeconds();

    private GameStartResolver() {}

    record ResolvedStart(Instant startDate, LocalDate startDay) {}

    static ResolvedStart resolve(GameStart start, Clock clock) {
        if (!ZoneId.getAvailableZoneIds().contains(start.timeZone())) {
            throw new GameSettingNotAllowedException();
        }
        ZoneId zone = ZoneId.of(start.timeZone());
        LocalDate today = LocalDate.now(clock.withZone(zone));
        LocalDate date = start.date();
        if (date.isAfter(today) || date.isBefore(today.minusYears(MAX_AGE_YEARS))) {
            throw new LoggedGameInputException();
        }

        Instant at = start.at();
        if (at == null) {
            return new ResolvedStart(date.atStartOfDay(zone).toInstant(), date);
        }
        if (!isOnDate(at, date, zone) || at.isAfter(clock.instant().plus(CLOCK_SKEW_ALLOWANCE))) {
            throw new LoggedGameInputException();
        }
        return new ResolvedStart(at, null);
    }

    private static boolean isOnDate(Instant at, LocalDate date, ZoneId zone) {
        long utcDaysFromDate = Math.floorDiv(at.getEpochSecond(), SECONDS_PER_DAY) - date.toEpochDay();
        return Math.abs(utcDaysFromDate) <= 1 && at.atZone(zone).toLocalDate().equals(date);
    }
}
