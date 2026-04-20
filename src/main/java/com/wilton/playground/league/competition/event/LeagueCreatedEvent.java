package com.wilton.playground.league.competition.event;

public record LeagueCreatedEvent(Long leagueId, Long organizationId, Long chatRoomId, Long createdById) {}
