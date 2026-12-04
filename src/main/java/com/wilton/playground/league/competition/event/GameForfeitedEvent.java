package com.wilton.playground.league.competition.event;

public record GameForfeitedEvent(Long gameId, Long leagueId, Long winnerTeamInstanceId, Long forfeitedById) {}
