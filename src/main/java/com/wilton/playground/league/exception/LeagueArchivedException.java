package com.wilton.playground.league.exception;

public class LeagueArchivedException extends RuntimeException {

    private final Long leagueId;

    public LeagueArchivedException(Long leagueId) {
        super("League " + leagueId + " is archived");
        this.leagueId = leagueId;
    }

    public Long getLeagueId() {
        return leagueId;
    }
}
