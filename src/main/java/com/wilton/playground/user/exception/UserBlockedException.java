package com.wilton.playground.user.exception;

public class UserBlockedException extends RuntimeException {

    public UserBlockedException(Long userId) {
        super("Cannot send invitation: user " + userId + " is blocked or has blocked you");
    }
}
