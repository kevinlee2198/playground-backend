package com.wilton.playground.league.exception;

public class PlaceholderHasReferencesException extends RuntimeException {

    private final Long playerId;
    private final long referenceCount;

    public PlaceholderHasReferencesException(Long playerId, long referenceCount) {
        super("LeaguePlayer " + playerId + " has " + referenceCount + " active roster reference(s)");
        this.playerId = playerId;
        this.referenceCount = referenceCount;
    }

    public Long getPlayerId() {
        return playerId;
    }

    public long getReferenceCount() {
        return referenceCount;
    }
}
