package com.wilton.playground.league.exception;

public class InvalidTimezoneException extends RuntimeException {

    public InvalidTimezoneException() {
        super("The timezone is not one the server knows");
    }
}
