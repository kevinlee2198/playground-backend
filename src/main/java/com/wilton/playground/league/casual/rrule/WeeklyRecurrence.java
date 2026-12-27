package com.wilton.playground.league.casual.rrule;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeSet;

public record WeeklyRecurrence(int intervalWeeks, Set<DayOfWeek> byDay, LocalDate untilDate, Integer count) {

    static final DateTimeFormatter UNTIL_FORMAT = DateTimeFormatter.ofPattern("uuuuMMdd'T235959'");

    public WeeklyRecurrence {
        byDay = byDay == null ? Set.of() : Set.copyOf(byDay);
    }

    public Set<DayOfWeek> effectiveDays(LocalDate dtstartDate) {
        return byDay.isEmpty() ? Set.of(dtstartDate.getDayOfWeek()) : byDay;
    }

    public String toRrule() {
        if (untilDate != null && count != null) {
            throw new IllegalStateException("UNTIL and COUNT are mutually exclusive");
        }
        StringBuilder rrule = new StringBuilder("FREQ=WEEKLY;INTERVAL=").append(intervalWeeks);
        if (!byDay.isEmpty()) {
            StringJoiner days = new StringJoiner(",", ";BYDAY=", "");
            for (DayOfWeek day : new TreeSet<>(byDay)) {
                days.add(day.name().substring(0, 2));
            }
            rrule.append(days);
        }
        if (untilDate != null) {
            rrule.append(";UNTIL=").append(UNTIL_FORMAT.format(untilDate));
        }
        if (count != null) {
            rrule.append(";COUNT=").append(count);
        }
        return rrule.toString();
    }
}
