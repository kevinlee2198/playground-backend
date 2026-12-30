package com.wilton.playground.league.exception;

public class CrossLeaguePlayerException extends RuntimeException {

    private final Long leagueId;

    public CrossLeaguePlayerException(Long leagueId) {
        super("The two seasons are not of the same league");
        this.leagueId = leagueId;
    }

    public Long getLeagueId() {
        return leagueId;
    }
}
