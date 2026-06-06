package com.wilton.playground.league.competition.event;

public record GameCancelledEvent(Long gameId, Long leagueId, Long cancelledById) {}
