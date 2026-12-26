package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;

public class GameResultAlreadyConfirmedException extends RefusedException {

    public GameResultAlreadyConfirmedException(Long gameId) {
        super("Game " + gameId + " result is already confirmed");
    }
}
