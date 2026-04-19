package com.wilton.playground.league.exception;

public class LeagueTeamNotFoundException extends RuntimeException {

    public LeagueTeamNotFoundException(Long id) {
        super("LeagueTeam " + id + " not found");
    }
}
