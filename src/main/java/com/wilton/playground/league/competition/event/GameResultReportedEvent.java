package com.wilton.playground.league.competition.event;

import java.util.UUID;

public record GameResultReportedEvent(UUID eventId, Long gameId, Long gameResultId, Long leagueId, Long reportedById) {

    public GameResultReportedEvent(Long gameId, Long gameResultId, Long leagueId, Long reportedById) {
        this(UUID.randomUUID(), gameId, gameResultId, leagueId, reportedById);
    }
}
