package com.wilton.playground.league.exception;

public class SeasonNotMutableException extends RuntimeException {

    public SeasonNotMutableException(Long seasonId) {
        super("Season " + seasonId + " is not mutable (COMPLETED)");
    }
}
