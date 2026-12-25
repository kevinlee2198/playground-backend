package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.InputException;

public class GameDescriptionTooLongException extends InputException {

    public GameDescriptionTooLongException() {
        super("The description of this game is too long");
    }
}
