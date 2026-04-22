package com.wilton.playground.league.exception;

public class ArchivedLeagueTeamException extends RuntimeException {

    private final Long teamId;

    public ArchivedLeagueTeamException(Long teamId) {
        super("LeagueTeam " + teamId + " is archived and cannot be modified");
        this.teamId = teamId;
    }

    public Long getTeamId() {
        return teamId;
    }
}
