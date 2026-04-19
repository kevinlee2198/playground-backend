package com.wilton.playground.league.exception;

public class LeagueArchivedException extends RuntimeException {

    public LeagueArchivedException(Long leagueId) {
        super("League " + leagueId + " is archived");
    }
}
