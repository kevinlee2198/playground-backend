package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;

public class ScoreNotEnteredException extends RefusedException {

    public ScoreNotEnteredException() {
        super("The game has no score");
    }
}
