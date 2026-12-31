package com.wilton.playground.core.service.dto.event;

import java.util.UUID;

/**
 * A SCHEDULED game was cancelled by itself. The last day of a series and archiving a league or group cancel games
 * without this event.
 */
public record GameCancelledEvent(UUID eventId, Long gameId, Long actorId) {

    public GameCancelledEvent(Long gameId, Long actorId) {
        this(UUID.randomUUID(), gameId, actorId);
    }
}
