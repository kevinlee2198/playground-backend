package com.wilton.playground.league.competition.event;

public record SeasonCreatedEvent(Long seasonId, Long leagueId, Long createdById) {}
