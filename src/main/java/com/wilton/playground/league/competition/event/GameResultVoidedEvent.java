package com.wilton.playground.league.competition.event;

import java.util.List;
import java.util.UUID;

public record GameResultVoidedEvent(
        UUID eventId,
        Long gameId,
        Long leagueId,
        Long actorId,
        String reason,
        Long winnerSideId,
        List<Long> sourceLeagueTeamIds) {

    public GameResultVoidedEvent(
            Long gameId,
            Long leagueId,
            Long actorId,
            String reason,
            Long winnerSideId,
            List<Long> sourceLeagueTeamIds) {
        this(UUID.randomUUID(), gameId, leagueId, actorId, reason, winnerSideId, sourceLeagueTeamIds);
    }
}
