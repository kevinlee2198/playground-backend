package com.wilton.playground.core.service.dto.event;

import java.time.Instant;

/**
 * A SCHEDULED game was cancelled. Pushed on {@code gameEvents} and consumed as an application event by
 * the league notification fan-out, which ignores non-league games ({@code leagueId == null}).
 */
public record GameCancelledEvent(
        Long gameId, Long leagueId, Long groupId, Long actorId, String reason, Instant occurredAt)
        implements GameSubscriptionEvent {}
