package com.wilton.playground.core.service.dto.event;

import java.util.UUID;

public record GameStartedEvent(UUID eventId, Long gameId) {

    public GameStartedEvent(Long gameId) {
        this(UUID.randomUUID(), gameId);
    }
}
