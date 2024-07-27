package com.wilton.playground.common.exception;

import org.springframework.security.core.AuthenticationException;

public class UnauthenticatedException extends AuthenticationException {
    public UnauthenticatedException(String msg, Throwable cause) {
        super(msg, cause);
    }

    public UnauthenticatedException(String msg) {
        super(msg);
    }

    public UnauthenticatedException() {
        super("User is not authenticated");
    }
}
