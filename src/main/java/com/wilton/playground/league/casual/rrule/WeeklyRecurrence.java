package com.wilton.playground.league.casual.rrule;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Set;

public record WeeklyRecurrence(int intervalWeeks, Set<DayOfWeek> byDay, LocalDate untilDate, Integer count) {

    public WeeklyRecurrence {
        byDay = byDay == null ? Set.of() : Set.copyOf(byDay);
    }
}
