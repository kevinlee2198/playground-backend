package com.wilton.playground.league.casual.controller.dto.error;

import com.wilton.playground.league.casual.rrule.RecurrenceField;

public record RecurrenceInvalidError(String message, RecurrenceField field, String code) {}
