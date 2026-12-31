package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;

public class LeagueTeamNotFoundException extends RefusedException {

    private final Long teamId;

    public LeagueTeamNotFoundException(Long id) {
        super("LeagueTeam " + id + " not found");
        this.teamId = id;
    }

    public Long getTeamId() {
        return teamId;
    }
}
