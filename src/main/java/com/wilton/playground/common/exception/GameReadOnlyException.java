package com.wilton.playground.common.exception;

public class GameReadOnlyException extends RefusedException {

    private final Long gameId;

    public GameReadOnlyException(Long gameId) {
        super("Game " + gameId + " is read-only: its league or group is archived");
        this.gameId = gameId;
    }

    public Long getGameId() {
        return gameId;
    }
}
