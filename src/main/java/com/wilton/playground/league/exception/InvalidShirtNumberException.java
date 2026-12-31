package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.InputException;

public class InvalidShirtNumberException extends InputException {

    public InvalidShirtNumberException() {
        super("The number on the shirt is not one to three digits");
    }
}
