package com.wilton.playground.league.competition.event;

public record LeaguePlayerRemovedEvent(Long playerId, Long leagueId, Long userId, Long removedById) {}
