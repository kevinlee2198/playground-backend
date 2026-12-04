package com.wilton.playground.league.casual.rrule;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Set;

public final class WeeklyRecurrences {

    private static final LocalTime END_OF_DAY = LocalTime.of(23, 59, 59);

    private WeeklyRecurrences() {}

    public static RruleSubset toSubset(WeeklyRecurrence recurrence, ZoneId zone) {
        Instant until = recurrence.untilDate() == null
                ? null
                : ZonedDateTime.of(recurrence.untilDate(), END_OF_DAY, zone).toInstant();
        return new RruleSubset(recurrence.intervalWeeks(), recurrence.byDay(), until, recurrence.count());
    }

    public static WeeklyRecurrence fromSubset(RruleSubset rule, ZonedDateTime dtstart) {
        LocalDate untilDate = rule.until() == null
                ? null
                : rule.until().atZone(dtstart.getZone()).toLocalDate();
        Set<DayOfWeek> byDay = rule.byDays().isEmpty() ? Set.of(dtstart.getDayOfWeek()) : rule.byDays();
        return new WeeklyRecurrence(rule.interval(), byDay, untilDate, rule.count());
    }
}
