package com.wilton.playground.core.service.dto.event;

import java.util.UUID;

/** A SCHEDULED game was cancelled. Archiving its league or group cancels it without this event. */
public record GameCancelledEvent(UUID eventId, Long gameId, Long actorId, String reason) {

    public GameCancelledEvent(Long gameId, Long actorId, String reason) {
        this(UUID.randomUUID(), gameId, actorId, reason);
    }
}
