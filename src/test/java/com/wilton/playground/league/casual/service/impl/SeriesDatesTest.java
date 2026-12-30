package com.wilton.playground.league.casual.service.impl;

import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.SUNDAY;
import static java.time.DayOfWeek.THURSDAY;
import static java.time.DayOfWeek.TUESDAY;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.util.TimeZones;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.service.dto.SeriesDate;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SeriesDatesTest {

    private static final String NEW_YORK = "America/New_York";
    private static final LocalDate TUESDAY_APRIL_21 = LocalDate.of(2026, 4, 21);

    @Test
    void everyWeek_onEachOfItsDays_withBothEndsOfTheWindow() {
        assertThat(between(series(1, TUESDAY_APRIL_21, TUESDAY, THURSDAY), TUESDAY_APRIL_21, day(5, 5)))
                .containsExactly(TUESDAY_APRIL_21, day(4, 23), day(4, 28), day(4, 30), day(5, 5));
    }

    @Test
    void noDate_isBeforeTheFirstDay() {
        GameSeries series = series(1, day(4, 22), TUESDAY);

        assertThat(between(series, day(4, 1), day(4, 27))).isEmpty();
        assertThat(between(series, day(4, 1), day(4, 28))).containsExactly(day(4, 28));
    }

    @Test
    void theLastDay_isIncluded_andNothingAfterIt() {
        GameSeries series = series(1, TUESDAY_APRIL_21, TUESDAY);
        series.setLastDay(day(5, 5));

        assertThat(between(series, TUESDAY_APRIL_21, day(6, 30)))
                .containsExactly(TUESDAY_APRIL_21, day(4, 28), day(5, 5));
        assertThat(between(series, day(5, 6), day(6, 30))).isEmpty();
        series.setLastDay(day(5, 4));
        assertThat(between(series, day(5, 1), day(6, 30))).isEmpty();
    }

    @Test
    void everySecondWeek_countsMondayWeeks_fromTheWeekOfTheFirstDay() {
        GameSeries series = series(2, TUESDAY_APRIL_21, MONDAY, THURSDAY);

        assertThat(between(series, TUESDAY_APRIL_21, day(5, 21)))
                .containsExactly(day(4, 23), day(5, 4), day(5, 7), day(5, 18), day(5, 21));
    }

    @Test
    void aFirstDayOnASunday_belongsToTheWeekThatEndsWithIt() {
        assertThat(between(series(2, day(4, 26), MONDAY, SUNDAY), day(4, 26), day(5, 11)))
                .containsExactly(day(4, 26), day(5, 4), day(5, 10));
    }

    @Test
    void everySecondWeek_keepsItsWeeks_yearsLater() {
        assertThat(between(series(2, TUESDAY_APRIL_21, TUESDAY), LocalDate.of(2031, 4, 1), LocalDate.of(2031, 4, 30)))
                .containsExactly(LocalDate.of(2031, 4, 1), LocalDate.of(2031, 4, 15), LocalDate.of(2031, 4, 29));
    }

    @Test
    void aSkippedDate_isStillADateOfTheSeries() {
        GameSeries series = series(1, TUESDAY_APRIL_21, TUESDAY);
        series.setSkipDates(new LocalDate[] {day(4, 28)});

        assertThat(between(series, day(4, 28), day(4, 28))).containsExactly(day(4, 28));
    }

    @Test
    void theClockTime_staysWhenTheClocksChange_andIsReadInTheGivenZone() {
        GameSeries series = series(1, TUESDAY_APRIL_21, TUESDAY);

        assertThat(startOn(series, day(10, 27), NEW_YORK)).isEqualTo(Instant.parse("2026-10-27T23:00:00Z"));
        assertThat(startOn(series, day(11, 3), NEW_YORK)).isEqualTo(Instant.parse("2026-11-04T00:00:00Z"));
        assertThat(startOn(series, day(11, 3), "Europe/Paris")).isEqualTo(Instant.parse("2026-11-03T18:00:00Z"));
        assertThat(SeriesDates.localStart(series, day(11, 3))).isEqualTo("2026-11-03T19:00");
    }

    @Test
    void aTimeThatTheChangeOfClocksSkips_movesForward_andOneThatComesTwice_isTheFirst() {
        GameSeries skipped = series(1, TUESDAY_APRIL_21, SUNDAY);
        skipped.setStartTime(LocalTime.of(2, 30));
        GameSeries twice = series(1, TUESDAY_APRIL_21, SUNDAY);
        twice.setStartTime(LocalTime.of(1, 30));

        assertThat(startOn(skipped, LocalDate.of(2027, 3, 14), NEW_YORK))
                .isEqualTo(Instant.parse("2027-03-14T07:30:00Z"));
        assertThat(startOn(twice, day(11, 1), NEW_YORK)).isEqualTo(Instant.parse("2026-11-01T05:30:00Z"));
    }

    private static List<LocalDate> between(GameSeries series, LocalDate from, LocalDate to) {
        return coming(series, NEW_YORK, from, to).stream().map(SeriesDate::date).toList();
    }

    private static Instant startOn(GameSeries series, LocalDate date, String timeZone) {
        return coming(series, timeZone, date, date).getFirst().start();
    }

    private static List<SeriesDate> coming(GameSeries series, String timeZone, LocalDate from, LocalDate to) {
        Instant startOfFrom = TimeZones.momentOf(from.atStartOfDay(), timeZone);
        return SeriesDates.comingWithoutAGame(series, timeZone, startOfFrom, to, Set.of());
    }

    private static LocalDate day(int month, int dayOfMonth) {
        return LocalDate.of(2026, month, dayOfMonth);
    }

    private static GameSeries series(int everyWeeks, LocalDate firstDay, DayOfWeek... days) {
        GameSeries series = new GameSeries();
        series.setEveryWeeks(everyWeeks);
        series.setDays(days);
        series.setFirstDay(firstDay);
        series.setStartTime(LocalTime.of(19, 0));
        return series;
    }
}
