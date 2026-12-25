package com.wilton.playground.common.exception;

/** A server-only input rule was violated; {@code code} is a stable machine code such as MUST_BE_POSITIVE. */
public class InvalidInputException extends RuntimeException {

    private final String field;
    private final String code;

    public InvalidInputException(String field, String code) {
        super(field == null ? code : field + ": " + code);
        this.field = field;
        this.code = code;
    }

    public String getField() {
        return field;
    }

    public String getCode() {
        return code;
    }
}
