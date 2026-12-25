package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.InputException;

public class NameBlankException extends InputException {

    public NameBlankException() {
        super("A name must not be blank");
    }
}
