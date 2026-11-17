package com.wilton.playground.league.competition.event;

public record LeagueArchivedEvent(Long leagueId, Long archivedById, int cancelledGameCount) {}
