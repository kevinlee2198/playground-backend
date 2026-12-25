package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.RefusedException;

public class InsufficientGameRoleException extends RefusedException {

    public InsufficientGameRoleException() {
        super("The role in this game does not allow this");
    }
}
