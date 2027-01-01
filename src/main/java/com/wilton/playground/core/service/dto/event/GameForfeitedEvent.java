package com.wilton.playground.core.service.dto.event;

import java.util.UUID;

public record GameForfeitedEvent(UUID eventId, Long gameId, Long leagueId, Long forfeitedById) {

    public GameForfeitedEvent(Long gameId, Long leagueId, Long forfeitedById) {
        this(UUID.randomUUID(), gameId, leagueId, forfeitedById);
    }
}
