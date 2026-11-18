package com.wilton.playground.core.service.dto.event;

import java.time.Instant;

/**
 * A SCHEDULED game was cancelled. Pushed on {@code gameEvents} and consumed as an application event by
 * the league notification fan-out, which ignores non-league games ({@code leagueId == null}). An owner archive's
 * cancels are pushed without the application event ({@code GameEventPublisher.pushAfterCommit}), so they notify
 * nobody per game.
 */
public record GameCancelledEvent(
        Long gameId, Long leagueId, Long groupId, Long actorId, String reason, Instant occurredAt)
        implements GameSubscriptionEvent {}
