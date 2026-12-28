package com.wilton.playground.core.service.dto.event;

import java.util.Map;
import java.util.UUID;

public record GameInvitationNotificationEvent(
        UUID eventId, Long recipientId, Long gameId, Long inviterId, Long invitationId) {

    public GameInvitationNotificationEvent(Long recipientId, Long gameId, Long inviterId, Long invitationId) {
        this(UUID.randomUUID(), recipientId, gameId, inviterId, invitationId);
    }

    public Map<String, Object> toTokenMap() {
        return Map.of("gameId", gameId, "inviterId", inviterId, "invitationId", invitationId);
    }
}
