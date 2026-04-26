package com.wilton.playground.league.exception;

public class CrossLeaguePlayerException extends RuntimeException {

    private final Long playerId;
    private final Long teamLeagueId;

    public CrossLeaguePlayerException(Long playerId, Long teamLeagueId) {
        super("Player " + playerId + " does not belong to league " + teamLeagueId);
        this.playerId = playerId;
        this.teamLeagueId = teamLeagueId;
    }

    public Long getPlayerId() {
        return playerId;
    }

    public Long getTeamLeagueId() {
        return teamLeagueId;
    }
}
