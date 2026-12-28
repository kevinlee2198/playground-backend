package com.wilton.playground.user.service.dto.event;

import java.util.UUID;

public record FollowRequestReceivedEvent(UUID eventId, Long recipientId, Long requesterId, Long requestId) {

    public FollowRequestReceivedEvent(Long recipientId, Long requesterId, Long requestId) {
        this(UUID.randomUUID(), recipientId, requesterId, requestId);
    }
}
