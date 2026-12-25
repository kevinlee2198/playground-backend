package com.wilton.playground.common.exception;

public class DuplicateException extends InputException {

    public DuplicateException() {
        super("Someone here is already in this game");
    }
}
