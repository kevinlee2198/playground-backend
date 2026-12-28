package com.wilton.playground.league.competition.event;

import java.util.UUID;

public record GameResultDisputedEvent(
        UUID eventId, Long gameId, Long leagueId, Long disputedById, Long reportedById, String note) {

    public GameResultDisputedEvent(Long gameId, Long leagueId, Long disputedById, Long reportedById, String note) {
        this(UUID.randomUUID(), gameId, leagueId, disputedById, reportedById, note);
    }
}
