package com.wilton.playground.league.competition.event;

import java.time.Instant;

public record GameRescheduledEvent(
        Long gameId, Long leagueId, Instant oldStartDate, Instant newStartDate, Long rescheduledById) {}
