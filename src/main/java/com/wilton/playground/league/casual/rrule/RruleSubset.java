package com.wilton.playground.league.casual.rrule;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeSet;

public record RruleSubset(int interval, Set<DayOfWeek> byDays, Instant until, Integer count) {

    static final DateTimeFormatter UNTIL_FORMAT = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'");

    public RruleSubset {
        byDays = Set.copyOf(byDays);
    }

    public String toRrule() {
        if (until != null && count != null) {
            throw new IllegalStateException("UNTIL and COUNT are mutually exclusive");
        }
        StringBuilder rrule = new StringBuilder("FREQ=WEEKLY;INTERVAL=").append(interval);
        if (!byDays.isEmpty()) {
            StringJoiner days = new StringJoiner(",", ";BYDAY=", "");
            for (DayOfWeek day : new TreeSet<>(byDays)) {
                days.add(day.name().substring(0, 2));
            }
            rrule.append(days);
        }
        if (until != null) {
            rrule.append(";UNTIL=").append(UNTIL_FORMAT.format(until.atOffset(ZoneOffset.UTC)));
        }
        if (count != null) {
            rrule.append(";COUNT=").append(count);
        }
        return rrule.toString();
    }
}
