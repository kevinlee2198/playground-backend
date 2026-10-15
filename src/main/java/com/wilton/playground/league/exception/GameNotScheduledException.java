package com.wilton.playground.league.exception;

import com.wilton.playground.common.shared.GameStatus;

/** Withdrawal is only possible while the materialized game is still SCHEDULED. */
public class GameNotScheduledException extends RuntimeException {

    private final Long gameId;
    private final GameStatus status;

    public GameNotScheduledException(Long gameId, GameStatus status) {
        super("Game " + gameId + " is " + status + ", not SCHEDULED");
        this.gameId = gameId;
        this.status = status;
    }

    public Long getGameId() {
        return gameId;
    }

    public GameStatus getStatus() {
        return status;
    }
}
