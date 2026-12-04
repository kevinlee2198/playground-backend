package com.wilton.playground.league.exception;

import com.wilton.playground.league.casual.rrule.RecurrenceField;

public class RecurrenceInvalidException extends RuntimeException {

    public static final String REQUIRED = "REQUIRED";
    public static final String OUT_OF_RANGE = "OUT_OF_RANGE";
    public static final String TOO_FAR = "TOO_FAR";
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
