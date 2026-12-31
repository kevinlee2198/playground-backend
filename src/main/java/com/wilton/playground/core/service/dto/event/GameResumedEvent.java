package com.wilton.playground.core.service.dto.event;

import java.util.UUID;

/** A CANCELLED game is on after all, at the time it had. With another time it is a {@link GameMovedEvent}. */
public record GameResumedEvent(UUID eventId, Long gameId, Long actorId) {

    public GameResumedEvent(Long gameId, Long actorId) {
        this(UUID.randomUUID(), gameId, actorId);
    }
}
