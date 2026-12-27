package com.wilton.playground.league.casual.rrule;

import com.wilton.playground.league.exception.RRuleInvalidException;
import com.wilton.playground.league.exception.RecurrenceInvalidException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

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

    public void validate(WeeklyRecurrence rule, LocalDate dtstartDate, RecurrenceField untilField) {
        if (rule.intervalWeeks() != 1 && rule.intervalWeeks() != 2) {
            throw new RecurrenceInvalidException(
                    RecurrenceField.INTERVAL_WEEKS, RecurrenceInvalidException.OUT_OF_RANGE);
        }
        if (rule.count() != null && (rule.count() < 1 || rule.count() > MAX_COUNT)) {
            throw new RecurrenceInvalidException(RecurrenceField.COUNT, RecurrenceInvalidException.OUT_OF_RANGE);
        }
        if (rule.untilDate() != null) {
            if (rule.untilDate().isBefore(dtstartDate)) {
                throw new RecurrenceInvalidException(untilField, RecurrenceInvalidException.BEFORE_DTSTART);
            }
            if (rule.untilDate().isAfter(dtstartDate.plusYears(MAX_UNTIL_YEARS))) {
                throw new RecurrenceInvalidException(untilField, RecurrenceInvalidException.TOO_FAR);
            }
        }
    }

    public WeeklyRecurrence parse(String rrule) {
        if (!StringUtils.hasText(rrule)) {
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
        LocalDate until = parseUntil(rrule, parts.get("UNTIL"));
        return new WeeklyRecurrence(interval, byDays, until, count);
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

    private LocalDate parseUntil(String rrule, String value) {
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value, WeeklyRecurrence.UNTIL_FORMAT);
        } catch (DateTimeParseException e) {
            throw new RRuleInvalidException(rrule, "UNTIL must be the end of a day, yyyyMMdd'T235959'");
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
