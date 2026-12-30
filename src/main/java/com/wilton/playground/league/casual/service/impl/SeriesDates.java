package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.util.TimeZones;
import com.wilton.playground.league.casual.domain.GameSeries;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Set;

/** The dates of a series, skipped ones included. A week starts on Monday; every second week counts from the first day's. */
final class SeriesDates {

    private SeriesDates() {}

    static List<LocalDate> between(GameSeries series, LocalDate from, LocalDate to) {
        LocalDate start = from.isBefore(series.getFirstDay()) ? series.getFirstDay() : from;
        LocalDate end = series.getLastDay() == null || to.isBefore(series.getLastDay()) ? to : series.getLastDay();
        if (start.isAfter(end)) {
            return List.of();
        }
        Set<DayOfWeek> days = Set.of(series.getDays());
        LocalDate firstMonday = mondayOf(series.getFirstDay());
        return start.datesUntil(end.plusDays(1))
                .filter(date -> days.contains(date.getDayOfWeek()))
                .filter(date -> ChronoUnit.WEEKS.between(firstMonday, mondayOf(date)) % series.getEveryWeeks() == 0)
                .toList();
    }

    static LocalDateTime localStart(GameSeries series, LocalDate date) {
        return date.atTime(series.getStartTime());
    }

    static Instant startOf(GameSeries series, LocalDate date, String timeZone) {
        return TimeZones.momentOf(localStart(series, date), timeZone);
    }

    private static LocalDate mondayOf(LocalDate date) {
        return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }
}
