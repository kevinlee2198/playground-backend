package com.wilton.playground.league.competition.event;

/**
 * Emitted when a {@link com.wilton.playground.league.competition.domain.LeaguePlayer} row is
 * created (placeholder or real-user) or when a previously {@code REMOVED} row is reactivated.
 * {@code userId} is null when the row is a placeholder.
 */
public record LeaguePlayerAddedEvent(Long playerId, Long leagueId, Long userId, String displayName, Long addedById) {}
