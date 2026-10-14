package com.wilton.playground.league.casual.controller.dto.error;

public record RRuleInvalidError(String message, String rrule, String reason) {}
