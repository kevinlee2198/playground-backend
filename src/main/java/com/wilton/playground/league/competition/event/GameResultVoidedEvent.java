package com.wilton.playground.league.competition.event;

import java.util.List;

public record GameResultVoidedEvent(
        Long gameId,
        Long leagueId,
        Long actorId,
        String reason,
        Long winnerTeamInstanceId,
        List<Long> sourceLeagueTeamIds) {}
