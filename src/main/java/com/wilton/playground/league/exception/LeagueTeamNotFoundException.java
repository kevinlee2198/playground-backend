package com.wilton.playground.league.exception;

public class LeagueTeamNotFoundException extends RuntimeException {

    private final Long teamId;

    public LeagueTeamNotFoundException(Long id) {
        super("LeagueTeam " + id + " not found");
        this.teamId = id;
    }

    public Long getTeamId() {
        return teamId;
    }
}
