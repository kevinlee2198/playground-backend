package com.wilton.playground.league.exception;

public class InsufficientLeagueRoleException extends RuntimeException {

    public InsufficientLeagueRoleException(Long leagueId, String requiredRole) {
        super("Insufficient role on League " + leagueId + ": requires " + requiredRole);
    }
}
