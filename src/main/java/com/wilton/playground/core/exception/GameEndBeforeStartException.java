package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.RefusedException;

public class GameEndBeforeStartException extends RefusedException {

    public GameEndBeforeStartException() {
        super("A game cannot end before it starts");
    }
}
