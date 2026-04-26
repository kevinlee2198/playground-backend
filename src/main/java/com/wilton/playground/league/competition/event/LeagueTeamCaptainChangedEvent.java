package com.wilton.playground.league.competition.event;

public record LeagueTeamCaptainChangedEvent(
        Long teamId, Long leagueId, Long previousCaptainUserId, Long newCaptainUserId, Long changedById) {}
