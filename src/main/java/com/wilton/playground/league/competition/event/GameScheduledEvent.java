package com.wilton.playground.league.competition.event;

import java.util.UUID;

public record GameScheduledEvent(UUID eventId, Long gameId, Long leagueId, Long seasonId, Long scheduledById) {

    public GameScheduledEvent(Long gameId, Long leagueId, Long seasonId, Long scheduledById) {
        this(UUID.randomUUID(), gameId, leagueId, seasonId, scheduledById);
    }
}
