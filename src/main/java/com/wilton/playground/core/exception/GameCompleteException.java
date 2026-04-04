package com.wilton.playground.core.exception;

public class GameCompleteException extends RuntimeException {

    public GameCompleteException(Long gameId) {
        super("Game " + gameId + " is complete and cannot accept new invitations");
    }
}
