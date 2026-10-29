package com.wilton.playground.league.casual.rrule;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Set;

/**
 * Structured weekly recurrence exchanged over GraphQL in place of raw RRULE text (design I7).
 * Stored as an RRULE via {@link WeeklyRecurrences#toSubset} and {@link RruleSubset#toRrule()}.
 *
 * @param intervalWeeks 1 or 2
 * @param byDay weekdays the series fires on; empty on input means dtstart's weekday, never empty on
 *     output
 * @param untilDate last day of the series as a group-timezone local date, null when open-ended or
 *     count-bounded
 * @param count total number of occurrences, null when open-ended or until-bounded
 */
public record WeeklyRecurrence(int intervalWeeks, Set<DayOfWeek> byDay, LocalDate untilDate, Integer count) {

    public WeeklyRecurrence {
        byDay = byDay == null ? Set.of() : Set.copyOf(byDay);
    }
}
