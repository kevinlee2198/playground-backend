package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.InputException;

public class LoggedGameInputException extends InputException {

    public LoggedGameInputException() {
        super("What was entered does not describe a game that was played");
    }
}
