package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.InputException;

public class GameDatesOutOfOrderException extends InputException {

    public GameDatesOutOfOrderException() {
        super("A game cannot start after it ends");
    }
}
