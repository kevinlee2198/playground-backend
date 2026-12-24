package com.wilton.playground.common.exception;

public abstract class InputException extends RuntimeException {

    protected InputException(String message) {
        super(message);
    }
}
