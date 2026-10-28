package com.wilton.playground.league.exception;

public class GameResultNotConfirmedException extends RuntimeException {

    private final Long gameId;

    public GameResultNotConfirmedException(Long gameId) {
        super("Game " + gameId + " has no confirmed result");
        this.gameId = gameId;
    }

    public Long getGameId() {
        return gameId;
    }
}
