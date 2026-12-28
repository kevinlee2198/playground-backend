package com.wilton.playground.user.service.dto.event;

import java.util.UUID;

public record FollowRequestApprovedEvent(UUID eventId, Long requesterId, Long approverId) {

    public FollowRequestApprovedEvent(Long requesterId, Long approverId) {
        this(UUID.randomUUID(), requesterId, approverId);
    }
}
