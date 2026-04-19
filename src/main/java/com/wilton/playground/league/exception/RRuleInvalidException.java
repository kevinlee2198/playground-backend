package com.wilton.playground.league.exception;

public class RRuleInvalidException extends RuntimeException {

    public RRuleInvalidException(String rrule, String reason) {
        super("Invalid RRULE '" + rrule + "': " + reason);
    }
}
