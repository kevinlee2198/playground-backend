package com.wilton.playground.common.exception;

public class AlreadyParticipantException extends RuntimeException {

    public AlreadyParticipantException(String userId, Long gameId) {
        super("User " + userId + " is already a participant in game " + gameId);
    }
}
