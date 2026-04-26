package com.wilton.playground.league.competition.event;

public record LeaguePlayerSwappedEvent(
        Long teamId, Long leagueId, Long fromPlayerId, Long toPlayerId, Long swappedById) {}
