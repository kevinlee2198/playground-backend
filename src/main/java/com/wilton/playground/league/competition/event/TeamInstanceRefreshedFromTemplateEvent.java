package com.wilton.playground.league.competition.event;

public record TeamInstanceRefreshedFromTemplateEvent(
        Long teamInstanceId, Long sourceTeamId, Long gameId, Long refreshedById) {}
