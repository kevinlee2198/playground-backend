package com.wilton.playground.common.exception;

public class InputNotAcceptedException extends InputException {

    public InputNotAcceptedException() {
        super("What was entered cannot be used");
    }
}
