package com.wilton.playground.common.exception;

public class SizeExceededException extends InputException {

    public SizeExceededException() {
        super("Too many or too long");
    }
}
