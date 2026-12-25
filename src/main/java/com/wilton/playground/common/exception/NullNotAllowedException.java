package com.wilton.playground.common.exception;

public class NullNotAllowedException extends RefusedException {

    private final String field;

    public NullNotAllowedException(String field) {
        super("This field cannot be cleared");
        this.field = field;
    }

    public String getField() {
        return field;
    }
}
