package com.wilton.playground.league.exception;

public class LeagueNotFoundException extends RuntimeException {

    public LeagueNotFoundException(Long id) {
        super("League " + id + " not found");
    }
}
