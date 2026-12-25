package com.wilton.playground.league.exception;

public class ScoreValidationException extends RuntimeException {

    private final ScoreErrorCode code;

    public ScoreValidationException(ScoreErrorCode code) {
        super("The scores do not fit the game");
        this.code = code;
    }

    public ScoreErrorCode getCode() {
        return code;
    }
}
