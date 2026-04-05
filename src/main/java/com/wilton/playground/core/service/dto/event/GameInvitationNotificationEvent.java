package com.wilton.playground.core.service.dto.event;

import java.util.Map;

public record GameInvitationNotificationEvent(String recipientId, Long gameId, String inviterId, Long invitationId) {

    public Map<String, Object> toTokenMap() {
        return Map.of("gameId", gameId, "inviterId", inviterId, "invitationId", invitationId);
    }
}
