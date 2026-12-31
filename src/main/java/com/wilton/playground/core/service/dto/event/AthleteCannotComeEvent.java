package com.wilton.playground.core.service.dto.event;

import java.util.UUID;

public record AthleteCannotComeEvent(UUID eventId, Long gameId, Long userId, boolean late, Long inviterId) {

    public AthleteCannotComeEvent(Long gameId, Long userId, boolean late, Long inviterId) {
        this(UUID.randomUUID(), gameId, userId, late, inviterId);
    }
}
