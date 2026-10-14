package com.wilton.playground.league.casual.rrule;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Expands a validated {@link RruleSubset} into concrete occurrence dates inside a query window.
 * All arithmetic happens on group-timezone {@link LocalDate}s (PR 9 spec §2.2, §3.5).
 *
 * <p><b>Anchoring invariant:</b> iteration always starts at DTSTART's local date regardless of the
 * query window. {@code COUNT} counts every rule match since DTSTART — never matches inside the
 * window — and {@code UNTIL} is an absolute bound (converted to a local date in the group's
 * timezone, compared inclusively). A single-day window therefore yields an occurrence only when
 * that date is a genuine occurrence of the whole rule.
 *
 * <p><b>Week parity:</b> {@code INTERVAL=2} counts Monday-start calendar weeks from DTSTART's week —
 * RFC 5545's default {@code WKST=MO} — so multi-day {@code BYDAY} rules match what standard RRULE
 * clients preview. Absent {@code BYDAY} defaults to DTSTART's weekday.
 */
@Component
public class WeeklyRruleExpander {

    /** Hard cap on occurrences returned per call; longer expansions are truncated (spec §2.2). */
    public static final int MAX_OCCURRENCES_PER_CALL = 100;

    /**
     * Returns the rule's occurrence dates within {@code [from, to]} (both inclusive), ascending,
     * truncated to {@link #MAX_OCCURRENCES_PER_CALL}. {@code dtstart} carries both the anchor
     * wall-clock date and the group's timezone.
     */
    public List<LocalDate> expand(RruleSubset rule, ZonedDateTime dtstart, LocalDate from, LocalDate to) {
        LocalDate dtstartDate = dtstart.toLocalDate();
        if (to.isBefore(from) || to.isBefore(dtstartDate)) {
            return List.of();
        }

        Set<DayOfWeek> byDays = rule.byDays().isEmpty() ? Set.of(dtstartDate.getDayOfWeek()) : rule.byDays();
        LocalDate untilDate = rule.until() == null
                ? null
                : rule.until().atZone(dtstart.getZone()).toLocalDate();
        LocalDate anchorWeek = weekStart(dtstartDate);

        List<LocalDate> occurrences = new ArrayList<>();
        int matches = 0;
        LocalDate cursor = startCursor(rule, dtstartDate, anchorWeek, from);
        while (!cursor.isAfter(to) && (untilDate == null || !cursor.isAfter(untilDate))) {
            long weekIndex = ChronoUnit.WEEKS.between(anchorWeek, weekStart(cursor));
            if (weekIndex % rule.interval() == 0 && byDays.contains(cursor.getDayOfWeek())) {
                matches++;
                if (!cursor.isBefore(from)) {
                    occurrences.add(cursor);
                    if (occurrences.size() == MAX_OCCURRENCES_PER_CALL) {
                        break;
                    }
                }
                if (rule.count() != null && matches == rule.count()) {
                    break;
                }
            }
            cursor = cursor.plusDays(1);
        }
        return occurrences;
    }

    /**
     * COUNT rules must walk from DTSTART so every match is counted; unbounded/UNTIL rules may
     * fast-forward to the start of the parity week containing (or preceding) the window start,
     * but never before DTSTART.
     */
    private static LocalDate startCursor(
            RruleSubset rule, LocalDate dtstartDate, LocalDate anchorWeek, LocalDate from) {
        if (rule.count() != null || !from.isAfter(dtstartDate)) {
            return dtstartDate;
        }
        long blockDays = 7L * rule.interval();
        long daysAhead = ChronoUnit.DAYS.between(anchorWeek, from);
        LocalDate blockStart = anchorWeek.plusDays(daysAhead / blockDays * blockDays);
        return blockStart.isBefore(dtstartDate) ? dtstartDate : blockStart;
    }

    private static LocalDate weekStart(LocalDate date) {
        return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }
}
