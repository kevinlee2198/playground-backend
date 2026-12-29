package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.InputException;

public class EmptyNameException extends InputException {

    public EmptyNameException() {
        super("The name is empty");
    }
}
