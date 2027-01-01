package com.wilton.playground.core.service.dto.event;

import java.util.UUID;

public record GameResultReopenedEvent(
        UUID eventId, Long gameId, Long leagueId, Long reopenedById, String reason, boolean stillAhead) {

    public GameResultReopenedEvent(Long gameId, Long leagueId, Long reopenedById, String reason, boolean stillAhead) {
        this(UUID.randomUUID(), gameId, leagueId, reopenedById, reason, stillAhead);
    }
}
