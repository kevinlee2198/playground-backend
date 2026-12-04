package com.wilton.playground.league.competition.event;

public record LeaguePlayerAddedEvent(Long playerId, Long leagueId, Long userId, String displayName, Long addedById) {}
