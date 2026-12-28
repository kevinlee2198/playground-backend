package com.wilton.playground.league.competition.event;

import java.util.UUID;

public record GameResultConfirmedEvent(
        UUID eventId, Long gameId, Long gameResultId, Long leagueId, Long confirmedById) {

    public GameResultConfirmedEvent(Long gameId, Long gameResultId, Long leagueId, Long confirmedById) {
        this(UUID.randomUUID(), gameId, gameResultId, leagueId, confirmedById);
    }
}
