package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.InputException;

public class InvalidTimezoneException extends InputException {

    public InvalidTimezoneException() {
        super("The timezone is not one the server knows");
    }
}
