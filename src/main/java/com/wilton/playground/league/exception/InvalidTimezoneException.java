package com.wilton.playground.league.exception;

public class InvalidTimezoneException extends RuntimeException {

    public InvalidTimezoneException(String timezone) {
        super("Invalid timezone: " + timezone);
    }
}
