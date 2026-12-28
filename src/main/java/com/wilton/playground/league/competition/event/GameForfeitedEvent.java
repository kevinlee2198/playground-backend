package com.wilton.playground.league.competition.event;

import java.util.UUID;

public record GameForfeitedEvent(
        UUID eventId, Long gameId, Long leagueId, Long winnerTeamInstanceId, Long forfeitedById) {

    public GameForfeitedEvent(Long gameId, Long leagueId, Long winnerTeamInstanceId, Long forfeitedById) {
        this(UUID.randomUUID(), gameId, leagueId, winnerTeamInstanceId, forfeitedById);
    }
}
