package com.wilton.playground.common.exception;

public abstract class RefusedException extends RuntimeException {

    protected RefusedException(String message) {
        super(message);
    }
}
