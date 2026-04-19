package com.wilton.playground.league.exception;

public class CrossLeaguePlayerException extends RuntimeException {

    public CrossLeaguePlayerException(Long playerId, Long teamLeagueId) {
        super("Player " + playerId + " does not belong to league " + teamLeagueId);
    }
}
