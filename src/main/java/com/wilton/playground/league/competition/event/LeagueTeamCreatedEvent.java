package com.wilton.playground.league.competition.event;

public record LeagueTeamCreatedEvent(Long teamId, Long seasonId, Long leagueId, Long createdById) {}
