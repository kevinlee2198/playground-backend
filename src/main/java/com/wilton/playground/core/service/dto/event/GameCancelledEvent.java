package com.wilton.playground.core.service.dto.event;

import java.util.UUID;

/**
 * A SCHEDULED game was cancelled. An application event for the league's notifications, which ignore non-league games
 * ({@code leagueId == null}). An owner archive publishes none, so its cancels notify nobody per game.
 */
public record GameCancelledEvent(UUID eventId, Long gameId, Long leagueId, Long groupId, Long actorId, String reason) {

    public GameCancelledEvent(Long gameId, Long leagueId, Long groupId, Long actorId, String reason) {
        this(UUID.randomUUID(), gameId, leagueId, groupId, actorId, reason);
    }
}
