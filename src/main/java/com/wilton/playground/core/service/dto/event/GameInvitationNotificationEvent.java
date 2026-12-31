package com.wilton.playground.core.service.dto.event;

import java.util.Map;
import java.util.UUID;

public record GameInvitationNotificationEvent(UUID eventId, Long recipientId, Long gameId, Long inviterId) {

    public GameInvitationNotificationEvent(Long recipientId, Long gameId, Long inviterId) {
        this(UUID.randomUUID(), recipientId, gameId, inviterId);
    }

    public Map<String, Object> toTokenMap() {
        return Map.of("gameId", gameId, "inviterId", inviterId);
    }
}
