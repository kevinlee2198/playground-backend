package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.util.TimeZones;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.service.dto.SeriesDate;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

final class SeriesDates {

    private SeriesDates() {}

    static List<SeriesDate> comingWithoutAGame(
            GameSeries series, String timeZone, Instant now, LocalDate to, Set<LocalDate> datesWithAGame) {
        return between(series, TimeZones.clockTimeOf(now, timeZone).toLocalDate(), to)
                .filter(date -> !datesWithAGame.contains(date))
                .map(date -> new SeriesDate(
                        series, date, TimeZones.momentOf(localStart(series, date), timeZone), series.isSkipped(date)))
                .filter(date -> date.start().isAfter(now))
                .toList();
    }

    static boolean isComing(GameSeries series, String timeZone, Instant now, LocalDate date) {
        return between(series, date, date).findAny().isPresent()
                && TimeZones.momentOf(localStart(series, date), timeZone).isAfter(now);
    }

    static LocalDateTime localStart(GameSeries series, LocalDate date) {
        return date.atTime(series.getStartTime());
    }

    static LocalDate earliestTodayAnywhere(Instant now) {
        return LocalDate.ofInstant(now, ZoneOffset.UTC).minusDays(1);
    }

    private static Stream<LocalDate> between(GameSeries series, LocalDate from, LocalDate to) {
        LocalDate start = from.isBefore(series.getFirstDay()) ? series.getFirstDay() : from;
        LocalDate end = series.getLastDay() == null || to.isBefore(series.getLastDay()) ? to : series.getLastDay();
        if (start.isAfter(end)) {
            return Stream.empty();
        }
        Set<DayOfWeek> days = Set.of(series.getDays());
        LocalDate firstMonday = mondayOf(series.getFirstDay());
        return start.datesUntil(end.plusDays(1))
                .filter(date -> days.contains(date.getDayOfWeek()))
                .filter(date -> ChronoUnit.WEEKS.between(firstMonday, mondayOf(date)) % series.getEveryWeeks() == 0);
    }

    private static LocalDate mondayOf(LocalDate date) {
        return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }
}
