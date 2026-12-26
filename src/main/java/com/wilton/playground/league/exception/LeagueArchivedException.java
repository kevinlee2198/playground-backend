package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;

public class LeagueArchivedException extends RefusedException {

    private final Long leagueId;

    public LeagueArchivedException(Long leagueId) {
        super("League " + leagueId + " is archived");
        this.leagueId = leagueId;
    }

    public Long getLeagueId() {
        return leagueId;
    }
}
