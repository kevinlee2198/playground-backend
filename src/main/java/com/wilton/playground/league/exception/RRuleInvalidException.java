package com.wilton.playground.league.exception;

public class RRuleInvalidException extends RuntimeException {

    private final String rrule;
    private final String reason;

    public RRuleInvalidException(String rrule, String reason) {
        super("Invalid RRULE '" + rrule + "': " + reason);
        this.rrule = rrule;
        this.reason = reason;
    }

    public String getRrule() {
        return rrule;
    }

    public String getReason() {
        return reason;
    }
}
