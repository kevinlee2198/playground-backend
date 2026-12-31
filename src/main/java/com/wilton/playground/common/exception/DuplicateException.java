package com.wilton.playground.common.exception;

public class DuplicateException extends InputException {

    public DuplicateException() {
        super("This is already there");
    }
}
