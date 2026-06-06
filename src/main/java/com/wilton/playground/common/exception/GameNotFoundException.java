package com.wilton.playground.common.exception;

public class GameNotFoundException extends RuntimeException {

    private final Long gameId;

    public GameNotFoundException(Long gameId) {
        super("Game " + gameId + " not found");
        this.gameId = gameId;
    }

    public GameNotFoundException(Long gameId, String message) {
        super(message);
        this.gameId = gameId;
    }

    public Long getGameId() {
        return gameId;
    }
}
