package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;

public class GameResultNotConfirmedException extends RefusedException {

    private final Long gameId;

    public GameResultNotConfirmedException(Long gameId) {
        super("Game " + gameId + " has no confirmed result");
        this.gameId = gameId;
    }

    public Long getGameId() {
        return gameId;
    }
}
