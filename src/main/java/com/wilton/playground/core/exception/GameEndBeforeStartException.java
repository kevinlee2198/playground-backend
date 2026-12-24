package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.RefusedException;

public class GameEndBeforeStartException extends RefusedException {

    public GameEndBeforeStartException(Long gameId) {
        super("Game " + gameId + " cannot end before it starts");
    }
}
