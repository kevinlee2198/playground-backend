package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.RefusedException;

public class ScoreOfAnotherSportException extends RefusedException {

    public ScoreOfAnotherSportException() {
        super("This score belongs to another sport");
    }
}
