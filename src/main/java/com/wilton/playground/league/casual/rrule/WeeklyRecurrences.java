package com.wilton.playground.league.casual.rrule;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Set;

public final class WeeklyRecurrences {

    private WeeklyRecurrences() {}

    public static RruleSubset toSubset(WeeklyRecurrence recurrence) {
        return new RruleSubset(
                recurrence.intervalWeeks(), recurrence.byDay(), recurrence.untilDate(), recurrence.count());
    }

    public static WeeklyRecurrence fromSubset(RruleSubset rule, LocalDate dtstartDate) {
        Set<DayOfWeek> byDay = rule.byDays().isEmpty() ? Set.of(dtstartDate.getDayOfWeek()) : rule.byDays();
        return new WeeklyRecurrence(rule.interval(), byDay, rule.until(), rule.count());
    }
}
