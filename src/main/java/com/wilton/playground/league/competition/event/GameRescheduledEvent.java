package com.wilton.playground.league.competition.event;

import java.time.Instant;

/**
 * Emitted after a scheduled Game's start time is changed. Carries the prior start instant so
 * notification listeners can render a "moved from X to Y" message without re-fetching audit
 * history.
 */
public record GameRescheduledEvent(
        Long gameId, Long leagueId, Instant oldStartDate, Instant newStartDate, Long rescheduledById) {}
