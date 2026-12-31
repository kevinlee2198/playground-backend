package com.wilton.playground.core.service.dto.event;

import java.util.UUID;

public record PlaceFreeEvent(UUID eventId, Long gameId, Long actorId) {

    public PlaceFreeEvent(Long gameId, Long actorId) {
        this(UUID.randomUUID(), gameId, actorId);
    }
}
