package com.wilton.playground.core.service.dto.event;

import java.time.Instant;
import java.util.UUID;

/**
 * A SCHEDULED game got another start, another place, or both.
 *
 * @param previousStart the start before, or null when the clock time at the place stayed the same
 */
public record GameMovedEvent(UUID eventId, Long gameId, Long actorId, Instant previousStart) {

    public GameMovedEvent(Long gameId, Long actorId, Instant previousStart) {
        this(UUID.randomUUID(), gameId, actorId, previousStart);
    }
}
