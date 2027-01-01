package com.wilton.playground.core.service.dto.event;

import java.util.UUID;

public record GameResultDisputedEvent(
        UUID eventId,
        Long gameId,
        Long leagueId,
        Long disputedById,
        Long reportedById,
        Long reportedSideId,
        String note) {

    public GameResultDisputedEvent(
            Long gameId, Long leagueId, Long disputedById, Long reportedById, Long reportedSideId, String note) {
        this(UUID.randomUUID(), gameId, leagueId, disputedById, reportedById, reportedSideId, note);
    }
}
