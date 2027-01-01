package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;

public class LeagueTeamNotFoundException extends RefusedException {

    public LeagueTeamNotFoundException(Long id) {
        super("LeagueTeam " + id + " not found");
    }
}
