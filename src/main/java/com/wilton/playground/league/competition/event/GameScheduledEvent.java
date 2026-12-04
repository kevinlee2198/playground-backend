package com.wilton.playground.league.competition.event;

public record GameScheduledEvent(Long gameId, Long leagueId, Long seasonId, Long scheduledById) {}
