package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;

public class GameResultNotReportedException extends RefusedException {

    public GameResultNotReportedException(Long gameId) {
        super("Game " + gameId + " has no reported result");
    }
}
