package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.util.TimeZones;
import com.wilton.playground.core.service.dto.GameStart;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

final class GameStartResolver {

    private static final int MAX_AGE_YEARS = 2;
    private static final Duration CLOCK_SKEW_ALLOWANCE = Duration.ofSeconds(60);

    private GameStartResolver() {}

    record ResolvedStart(Instant startDate, LocalDate startDay) {}

    static ResolvedStart resolve(GameStart start, String timeZone, Clock clock) {
        ZoneId zone = ZoneId.of(timeZone);
        LocalDate today = LocalDate.now(clock.withZone(zone));
        LocalDate date = start.date();
        if (date.isAfter(today) || date.isBefore(today.minusYears(MAX_AGE_YEARS))) {
            throw new InputNotAcceptedException();
        }

        LocalDateTime at = start.at();
        if (at == null) {
            return new ResolvedStart(date.atStartOfDay(zone).toInstant(), date);
        }
        Instant startDate = TimeZones.momentOf(at, timeZone);
        if (!at.toLocalDate().equals(date) || startDate.isAfter(clock.instant().plus(CLOCK_SKEW_ALLOWANCE))) {
            throw new InputNotAcceptedException();
        }
        return new ResolvedStart(startDate, null);
    }
}
