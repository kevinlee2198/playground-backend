package com.wilton.playground.league.casual.rrule;

import java.time.DayOfWeek;
import java.time.Instant;
import java.util.Set;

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

    public RruleSubset {
        byDays = Set.copyOf(byDays);
    }
}
