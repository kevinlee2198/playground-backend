package com.wilton.playground.league.exception;

public class InsufficientLeagueRoleException extends RuntimeException {

    private final Long leagueId;

    public InsufficientLeagueRoleException(Long leagueId, String requiredRole) {
        super("Insufficient role on League " + leagueId + ": requires " + requiredRole);
        this.leagueId = leagueId;
    }

    public Long getLeagueId() {
        return leagueId;
    }
}
