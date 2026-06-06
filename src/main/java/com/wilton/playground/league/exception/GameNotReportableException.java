package com.wilton.playground.league.exception;

import com.wilton.playground.common.shared.GameStatus;

/**
 * Thrown by {@code report} / {@code reportWithScore} / {@code confirm} when the target game's
 * status does not permit result actions (currently {@code CANCELLED} — a terminal state). Carries
 * the game id and the offending status so the controller can surface a typed {@code
 * GameNotReportableError}.
 */
public class GameNotReportableException extends RuntimeException {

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
