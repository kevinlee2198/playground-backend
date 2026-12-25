package com.wilton.playground.common.exception;

public class InvalidRequestException extends RefusedException {

    public InvalidRequestException() {
        super("This request does not fit together");
    }
}
