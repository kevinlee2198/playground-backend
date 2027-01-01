package com.wilton.playground.core.service.dto.event;

import java.util.UUID;

public record GameResultReportedEvent(
        UUID eventId, Long gameId, Long leagueId, Long reportedById, Long reportedSideId, boolean afterAnObjection) {

    public GameResultReportedEvent(
            Long gameId, Long leagueId, Long reportedById, Long reportedSideId, boolean afterAnObjection) {
        this(UUID.randomUUID(), gameId, leagueId, reportedById, reportedSideId, afterAnObjection);
    }
}
