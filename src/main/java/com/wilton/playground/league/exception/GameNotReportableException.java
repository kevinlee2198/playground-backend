package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;
import com.wilton.playground.common.shared.GameStatus;

public class GameNotReportableException extends RefusedException {

    private final Long gameId;
    private final GameStatus gameStatus;

    public GameNotReportableException(Long gameId, GameStatus gameStatus) {
        super("Game " + gameId + " is " + gameStatus + " and cannot accept result actions");
        this.gameId = gameId;
        this.gameStatus = gameStatus;
    }

    public Long getGameId() {
        return gameId;
    }

    public GameStatus getGameStatus() {
        return gameStatus;
    }
}
