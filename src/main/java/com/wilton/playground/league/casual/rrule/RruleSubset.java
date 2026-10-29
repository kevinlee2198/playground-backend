package com.wilton.playground.league.casual.rrule;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeSet;

/**
 * Parsed form of the narrow RFC 5545 RRULE subset supported for casual game series (PR 9 spec
 * §2.2): {@code FREQ=WEEKLY} only, {@code INTERVAL} 1 or 2, optional {@code BYDAY}, and at most
 * one of {@code UNTIL} / {@code COUNT}.
 *
 * @param interval week interval, 1 or 2
 * @param byDays weekdays the rule fires on; empty means "the weekday of DTSTART"
 * @param until absolute end bound (RFC 5545 UTC form), null when unbounded or COUNT-bounded;
 *     compared inclusively against the occurrence date in the group's timezone
 * @param count total number of occurrences since DTSTART, null when unbounded or UNTIL-bounded
 */
public record RruleSubset(int interval, Set<DayOfWeek> byDays, Instant until, Integer count) {

    /** RFC 5545 UTC date-time form used for {@code UNTIL}. */
    static final DateTimeFormatter UNTIL_FORMAT = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'");

    public RruleSubset {
        byDays = Set.copyOf(byDays);
    }

    /**
     * Renders the rule as RRULE text that {@link RruleValidator#parse} reads back to an equal
     * subset: {@code INTERVAL} always, {@code BYDAY} in Monday-first order, then {@code UNTIL} or
     * {@code COUNT} when set.
     *
     * @throws IllegalStateException when both {@code until} and {@code count} are set — the GraphQL
     *     {@code @oneOf} end input prevents this, so reaching it is a programming error
     */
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
