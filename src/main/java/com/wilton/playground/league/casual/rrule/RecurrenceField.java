package com.wilton.playground.league.casual.rrule;

/**
 * Input field a {@code RecurrenceInvalidException} points at; binds to the GraphQL
 * {@code RecurrenceField} enum by name.
 */
public enum RecurrenceField {
    INTERVAL_WEEKS,
    BY_DAY,
    UNTIL_DATE,
    COUNT,
    DTSTART
}
