package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.InputException;

public class GuestNameBlankException extends InputException {

    public GuestNameBlankException() {
        super("The name of a guest must not be blank");
    }
}
