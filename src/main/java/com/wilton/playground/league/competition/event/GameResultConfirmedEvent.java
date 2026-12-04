package com.wilton.playground.league.competition.event;

public record GameResultConfirmedEvent(Long gameId, Long gameResultId, Long leagueId, Long confirmedById) {}
