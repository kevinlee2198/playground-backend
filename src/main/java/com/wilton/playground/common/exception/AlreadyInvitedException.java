package com.wilton.playground.common.exception;

public class AlreadyInvitedException extends RuntimeException {

    public AlreadyInvitedException(String userId, Long gameId) {
        super("User " + userId + " already has a pending invitation for game " + gameId);
    }
}
