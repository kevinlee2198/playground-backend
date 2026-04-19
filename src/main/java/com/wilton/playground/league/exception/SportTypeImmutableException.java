package com.wilton.playground.league.exception;

public class SportTypeImmutableException extends RuntimeException {

    public SportTypeImmutableException(Long leagueId) {
        super("Sport type on League " + leagueId + " is immutable");
    }
}
