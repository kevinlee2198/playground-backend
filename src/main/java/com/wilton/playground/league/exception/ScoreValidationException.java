package com.wilton.playground.league.exception;

/**
 * Top-level validation failure for {@code reportGameResultWithScore} — issues that are not tied
 * to a specific {@code teamInstanceId} (sport mismatch, wrong team count). Per-team issues use
 * {@link TeamScoreException} instead.
 */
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
