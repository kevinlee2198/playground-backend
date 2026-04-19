package com.wilton.playground.league.exception;

public class LeaguePlayerNotFoundException extends RuntimeException {

    public LeaguePlayerNotFoundException(Long id) {
        super("LeaguePlayer " + id + " not found");
    }
}
