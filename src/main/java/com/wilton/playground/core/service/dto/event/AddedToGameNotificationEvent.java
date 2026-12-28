package com.wilton.playground.core.service.dto.event;

import java.util.List;
import java.util.UUID;

public record AddedToGameNotificationEvent(UUID eventId, Long gameId, Long actorId, List<Long> recipientIds) {

    public AddedToGameNotificationEvent(Long gameId, Long actorId, List<Long> recipientIds) {
        this(UUID.randomUUID(), gameId, actorId, recipientIds);
    }
}
