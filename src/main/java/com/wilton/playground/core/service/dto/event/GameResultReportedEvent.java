package com.wilton.playground.core.service.dto.event;

import java.util.UUID;

/** @param onlyAPersonEndsIt after an objection, and in a game that was added after it was played */
public record GameResultReportedEvent(
        UUID eventId, Long gameId, Long leagueId, Long reportedById, Long reportedSideId, boolean onlyAPersonEndsIt) {

    public GameResultReportedEvent(
            Long gameId, Long leagueId, Long reportedById, Long reportedSideId, boolean onlyAPersonEndsIt) {
        this(UUID.randomUUID(), gameId, leagueId, reportedById, reportedSideId, onlyAPersonEndsIt);
    }
}
