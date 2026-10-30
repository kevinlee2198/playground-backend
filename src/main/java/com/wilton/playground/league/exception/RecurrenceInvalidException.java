package com.wilton.playground.league.exception;

import com.wilton.playground.league.casual.rrule.RecurrenceField;

/**
 * A structured weekly recurrence breaks one of the series caps (design I7). {@code field} names
 * the offending input; {@code code} is one of the constants below.
 */
public class RecurrenceInvalidException extends RuntimeException {

    /** A required recurrence value is missing ({@code recurrence: null} on update). */
    public static final String REQUIRED = "REQUIRED";
    /** {@code intervalWeeks} not 1 or 2, or {@code count} outside [1, 260]. */
    public static final String OUT_OF_RANGE = "OUT_OF_RANGE";
    /** The end date is more than 5 years after dtstart's local date. */
    public static final String TOO_FAR = "TOO_FAR";
    /** The end date is before dtstart's local date. */
    public static final String BEFORE_DTSTART = "BEFORE_DTSTART";

    private final RecurrenceField field;
    private final String code;

    public RecurrenceInvalidException(RecurrenceField field, String code) {
        super("Invalid recurrence " + field + ": " + code);
        this.field = field;
        this.code = code;
    }

    public RecurrenceField getField() {
        return field;
    }

    public String getCode() {
        return code;
    }
}
