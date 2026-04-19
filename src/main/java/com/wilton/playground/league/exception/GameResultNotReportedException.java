package com.wilton.playground.league.exception;

public class GameResultNotReportedException extends RuntimeException {

    public GameResultNotReportedException(Long gameId) {
        super("Game " + gameId + " has no reported result");
    }
}
