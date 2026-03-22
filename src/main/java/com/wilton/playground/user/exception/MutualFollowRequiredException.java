package com.wilton.playground.user.exception;

public class MutualFollowRequiredException extends RuntimeException {

    public MutualFollowRequiredException(String message) {
        super(message);
    }
}
