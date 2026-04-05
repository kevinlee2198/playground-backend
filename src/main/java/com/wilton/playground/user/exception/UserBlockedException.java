package com.wilton.playground.user.exception;

public class UserBlockedException extends RuntimeException {

    public UserBlockedException(String userId) {
        super("Cannot send invitation: user " + userId + " is blocked or has blocked you");
    }
}
