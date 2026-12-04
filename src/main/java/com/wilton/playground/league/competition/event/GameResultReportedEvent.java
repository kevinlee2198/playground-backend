package com.wilton.playground.league.competition.event;

public record GameResultReportedEvent(Long gameId, Long gameResultId, Long leagueId, Long reportedById) {}
