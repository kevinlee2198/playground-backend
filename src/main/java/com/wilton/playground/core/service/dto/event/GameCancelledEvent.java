package com.wilton.playground.core.service.dto.event;

import java.time.Instant;

/**
 * A SCHEDULED game was cancelled. An application event for the league's notifications, which ignore non-league games
 * ({@code leagueId == null}). An owner archive publishes none, so its cancels notify nobody per game.
 */
public record GameCancelledEvent(
        Long gameId, Long leagueId, Long groupId, Long actorId, String reason, Instant occurredAt) {}
