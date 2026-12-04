package com.wilton.playground.league.competition.event;

public record LeagueTeamDeletedEvent(
        Long teamId, Long seasonId, Long leagueId, boolean hardDeleted, Long deletedById) {}
