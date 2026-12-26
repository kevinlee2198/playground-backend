package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;

public class InsufficientLeagueRoleException extends RefusedException {

    private final Long leagueId;

    public InsufficientLeagueRoleException(Long leagueId, String requiredRole) {
        super("Insufficient role on League " + leagueId + ": requires " + requiredRole);
        this.leagueId = leagueId;
    }

    public Long getLeagueId() {
        return leagueId;
    }
}
