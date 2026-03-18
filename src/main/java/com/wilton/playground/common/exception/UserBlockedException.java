package com.wilton.playground.common.exception;

public class UserBlockedException extends RuntimeException {

    public UserBlockedException(String userId) {
        super("Cannot send invitation: user " + userId + " is blocked or has blocked you");
    }
}
