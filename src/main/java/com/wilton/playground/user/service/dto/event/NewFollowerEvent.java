package com.wilton.playground.user.service.dto.event;

import java.util.UUID;

public record NewFollowerEvent(UUID eventId, Long recipientId, Long followerId) {

    public NewFollowerEvent(Long recipientId, Long followerId) {
        this(UUID.randomUUID(), recipientId, followerId);
    }
}
