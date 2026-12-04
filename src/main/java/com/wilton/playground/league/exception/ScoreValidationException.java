package com.wilton.playground.league.exception;

public class ScoreValidationException extends RuntimeException {

    private final ScoreErrorCode code;

    public ScoreValidationException(ScoreErrorCode code, String message) {
        super(message);
        this.code = code;
    }

    public ScoreErrorCode getCode() {
        return code;
    }
}
