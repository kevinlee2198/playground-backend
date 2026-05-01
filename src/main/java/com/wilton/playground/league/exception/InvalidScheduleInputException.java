package com.wilton.playground.league.exception;

/**
 * Validation failure for league schedule mutations whose input is structurally well-formed but
 * semantically inconsistent (e.g. home and away team are the same, season does not belong to the
 * supplied league, a team is not part of the season). Surfaces as {@code InvalidScheduleInputError}
 * to clients.
 */
public class InvalidScheduleInputException extends RuntimeException {

    public InvalidScheduleInputException(String message) {
        super(message);
    }
}
