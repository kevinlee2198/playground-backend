package com.wilton.playground.league.competition.event;

import java.time.Instant;
import java.util.UUID;

public record GameRescheduledEvent(
        UUID eventId, Long gameId, Long leagueId, Instant oldStartDate, Instant newStartDate, Long rescheduledById) {

    public GameRescheduledEvent(
            Long gameId, Long leagueId, Instant oldStartDate, Instant newStartDate, Long rescheduledById) {
        this(UUID.randomUUID(), gameId, leagueId, oldStartDate, newStartDate, rescheduledById);
    }
}
