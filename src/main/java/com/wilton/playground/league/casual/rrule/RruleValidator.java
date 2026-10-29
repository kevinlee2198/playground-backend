package com.wilton.playground.league.casual.rrule;

import com.wilton.playground.league.exception.RRuleInvalidException;
import com.wilton.playground.league.exception.RecurrenceInvalidException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Parses and validates the RRULE subset supported for game series (PR 9 spec §2.2). Everything
 * outside the subset is rejected with {@link RRuleInvalidException}: only {@code FREQ=WEEKLY};
 * {@code INTERVAL} ∈ {1, 2}; {@code BYDAY} limited to plain two-letter weekdays (no ordinals);
 * {@code UNTIL} xor {@code COUNT} xor neither; {@code UNTIL} in the RFC 5545 UTC form
 * ({@code yyyyMMdd'T'HHmmss'Z'}) and at most 5 years after DTSTART; {@code COUNT} ≤ 260.
 * {@link #parse} skips the 5-year bound (stored rules); the structured {@link #validate(RruleSubset,
 * Instant, ZoneId, RecurrenceField)} applies the caps with {@link RecurrenceInvalidException}.
 */
@Component
public class RruleValidator {

    static final int MAX_COUNT = 260;
    static final int MAX_UNTIL_YEARS = 5;

    private static final Set<String> ALLOWED_PARTS = Set.of("FREQ", "INTERVAL", "BYDAY", "UNTIL", "COUNT");
    private static final Map<String, DayOfWeek> BYDAY_CODES = Map.of(
            "MO", DayOfWeek.MONDAY,
            "TU", DayOfWeek.TUESDAY,
            "WE", DayOfWeek.WEDNESDAY,
            "TH", DayOfWeek.THURSDAY,
            "FR", DayOfWeek.FRIDAY,
            "SA", DayOfWeek.SATURDAY,
            "SU", DayOfWeek.SUNDAY);

    /**
     * Parses {@code rrule} into the supported subset, throwing {@link RRuleInvalidException} with
     * the offending detail on any violation. {@code dtstart} bounds {@code UNTIL}.
     */
    public RruleSubset validate(String rrule, Instant dtstart) {
        RruleSubset rule = parse(rrule);
        Instant bound =
                dtstart.atZone(ZoneOffset.UTC).plusYears(MAX_UNTIL_YEARS).toInstant();
        if (rule.until() != null && rule.until().isAfter(bound)) {
            throw new RRuleInvalidException(rrule, "UNTIL must be within " + MAX_UNTIL_YEARS + " years of DTSTART");
        }
        return rule;
    }

    /**
     * Checks a structured recurrence against the series caps (design I7), throwing {@link
     * RecurrenceInvalidException}: {@code interval} ∈ {1, 2}; {@code count} ∈ [1, 260]; {@code
     * until}'s local date in {@code zone} neither before dtstart's local date nor more than 5 years
     * after it. Until violations are reported on {@code untilField} — {@code UNTIL_DATE} when the
     * end changed, {@code DTSTART} when only dtstart moved.
     */
    public void validate(RruleSubset rule, Instant dtstart, ZoneId zone, RecurrenceField untilField) {
        if (rule.interval() != 1 && rule.interval() != 2) {
            throw new RecurrenceInvalidException(
                    RecurrenceField.INTERVAL_WEEKS, RecurrenceInvalidException.OUT_OF_RANGE);
        }
        if (rule.count() != null && (rule.count() < 1 || rule.count() > MAX_COUNT)) {
            throw new RecurrenceInvalidException(RecurrenceField.COUNT, RecurrenceInvalidException.OUT_OF_RANGE);
        }
        if (rule.until() != null) {
            LocalDate untilDate = rule.until().atZone(zone).toLocalDate();
            LocalDate dtstartDate = dtstart.atZone(zone).toLocalDate();
            if (untilDate.isBefore(dtstartDate)) {
                throw new RecurrenceInvalidException(untilField, RecurrenceInvalidException.BEFORE_DTSTART);
            }
            if (untilDate.isAfter(dtstartDate.plusYears(MAX_UNTIL_YEARS))) {
                throw new RecurrenceInvalidException(untilField, RecurrenceInvalidException.TOO_FAR);
            }
        }
    }

    /**
     * Parses {@code rrule} into the supported subset without the 5-year {@code UNTIL} bound — for
     * stored rules, which were bounded when written. Throws {@link RRuleInvalidException} on any
     * grammar violation.
     */
    public RruleSubset parse(String rrule) {
        if (rrule == null || rrule.isBlank()) {
            throw new RRuleInvalidException(String.valueOf(rrule), "rule must not be blank");
        }

        Map<String, String> parts = new HashMap<>();
        for (String part : rrule.split(";", -1)) {
            int separator = part.indexOf('=');
            if (separator <= 0 || separator == part.length() - 1) {
                throw new RRuleInvalidException(rrule, "malformed part '" + part + "'");
            }
            String key = part.substring(0, separator);
            if (!ALLOWED_PARTS.contains(key)) {
                throw new RRuleInvalidException(rrule, "unsupported part '" + key + "'");
            }
            if (parts.put(key, part.substring(separator + 1)) != null) {
                throw new RRuleInvalidException(rrule, "duplicate part '" + key + "'");
            }
        }

        if (!"WEEKLY".equals(parts.get("FREQ"))) {
            throw new RRuleInvalidException(rrule, "only FREQ=WEEKLY is supported");
        }
        if (parts.containsKey("UNTIL") && parts.containsKey("COUNT")) {
            throw new RRuleInvalidException(rrule, "UNTIL and COUNT are mutually exclusive");
        }

        int interval = parseInterval(rrule, parts.get("INTERVAL"));
        Set<DayOfWeek> byDays = parseByDays(rrule, parts.get("BYDAY"));
        Integer count = parseCount(rrule, parts.get("COUNT"));
        Instant until = parseUntil(rrule, parts.get("UNTIL"));
        return new RruleSubset(interval, byDays, until, count);
    }

    private int parseInterval(String rrule, String value) {
        if (value == null) {
            return 1;
        }
        int interval = parseInt(rrule, "INTERVAL", value);
        if (interval != 1 && interval != 2) {
            throw new RRuleInvalidException(rrule, "INTERVAL must be 1 or 2");
        }
        return interval;
    }

    private Set<DayOfWeek> parseByDays(String rrule, String value) {
        if (value == null) {
            return Set.of();
        }
        Set<DayOfWeek> byDays = EnumSet.noneOf(DayOfWeek.class);
        for (String code : value.split(",", -1)) {
            DayOfWeek day = BYDAY_CODES.get(code);
            if (day == null) {
                throw new RRuleInvalidException(rrule, "unsupported BYDAY value '" + code + "'");
            }
            byDays.add(day);
        }
        return byDays;
    }

    private Integer parseCount(String rrule, String value) {
        if (value == null) {
            return null;
        }
        int count = parseInt(rrule, "COUNT", value);
        if (count < 1 || count > MAX_COUNT) {
            throw new RRuleInvalidException(rrule, "COUNT must be between 1 and " + MAX_COUNT);
        }
        return count;
    }

    private Instant parseUntil(String rrule, String value) {
        if (value == null) {
            return null;
        }
        try {
            return LocalDateTime.parse(value, RruleSubset.UNTIL_FORMAT).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            throw new RRuleInvalidException(rrule, "UNTIL must use the UTC form yyyyMMdd'T'HHmmss'Z'");
        }
    }

    private int parseInt(String rrule, String key, String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new RRuleInvalidException(rrule, key + " must be an integer");
        }
    }
}
