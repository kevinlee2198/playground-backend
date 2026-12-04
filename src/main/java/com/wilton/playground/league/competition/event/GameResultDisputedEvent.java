package com.wilton.playground.league.competition.event;

public record GameResultDisputedEvent(Long gameId, Long leagueId, Long disputedById, Long reportedById, String note) {}
