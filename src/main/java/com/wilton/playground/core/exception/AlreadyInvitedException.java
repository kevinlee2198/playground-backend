package com.wilton.playground.core.exception;

public class AlreadyInvitedException extends RuntimeException {

    public AlreadyInvitedException(Long userId, Long gameId) {
        super("User " + userId + " already has a pending invitation for game " + gameId);
    }
}
