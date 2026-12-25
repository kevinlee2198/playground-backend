package com.wilton.playground.common.exception;

public class WrongStateException extends RefusedException {

    public WrongStateException() {
        super("This cannot be done in the current state");
    }
}
