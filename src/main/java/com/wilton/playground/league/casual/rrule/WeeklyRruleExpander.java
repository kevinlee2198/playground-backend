package com.wilton.playground.league.casual.rrule;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Expands a validated {@link RruleSubset} into concrete occurrence dates inside a query window.
 * All arithmetic happens on {@link LocalDate}s; no time zone takes part.
 *
 * <p><b>Anchoring invariant:</b> iteration always starts at DTSTART's date regardless of the
 * query window. {@code COUNT} counts every rule match since DTSTART — never matches inside the
 * window — and {@code UNTIL} is the last day, inclusive. A single-day window therefore yields an
 * occurrence only when that date is a genuine occurrence of the whole rule.
 *
 * <p><b>Week parity:</b> {@code INTERVAL=2} counts Monday-start calendar weeks from DTSTART's week —
 * RFC 5545's default {@code WKST=MO} — so multi-day {@code BYDAY} rules match what standard RRULE
 * clients preview. Absent {@code BYDAY} defaults to DTSTART's weekday.
 */
@Component
public class WeeklyRruleExpander {

    public static final int MAX_OCCURRENCES_PER_CALL = 100;

    public List<LocalDate> expand(RruleSubset rule, LocalDate dtstartDate, LocalDate from, LocalDate to) {
        if (to.isBefore(from) || to.isBefore(dtstartDate)) {
            return List.of();
        }

        Set<DayOfWeek> byDays = rule.byDays().isEmpty() ? Set.of(dtstartDate.getDayOfWeek()) : rule.byDays();
        LocalDate anchorWeek = weekStart(dtstartDate);

        List<LocalDate> occurrences = new ArrayList<>();
        int matches = 0;
        LocalDate cursor = startCursor(rule, dtstartDate, anchorWeek, from);
        while (!cursor.isAfter(to) && (rule.until() == null || !cursor.isAfter(rule.until()))) {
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
