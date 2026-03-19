package com.wilton.playground.common.exception;

public class GameCompleteException extends RuntimeException {

    public GameCompleteException(Long gameId) {
        super("Game " + gameId + " is complete and cannot accept new invitations");
    }
}
