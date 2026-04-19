package com.wilton.playground.league.exception;

public class GameResultAlreadyConfirmedException extends RuntimeException {

    public GameResultAlreadyConfirmedException(Long gameId) {
        super("Game " + gameId + " result is already confirmed");
    }
}
