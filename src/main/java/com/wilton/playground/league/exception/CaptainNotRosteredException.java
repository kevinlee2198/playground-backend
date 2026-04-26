package com.wilton.playground.league.exception;

public class CaptainNotRosteredException extends RuntimeException {

    private final Long teamId;
    private final Long userId;

    public CaptainNotRosteredException(Long teamId, Long userId) {
        super("User " + userId + " is not an active real-user roster member of LeagueTeam " + teamId);
        this.teamId = teamId;
        this.userId = userId;
    }

    public Long getTeamId() {
        return teamId;
    }

    public Long getUserId() {
        return userId;
    }
}
