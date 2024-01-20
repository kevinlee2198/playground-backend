package com.wilton.playground.game.statistic.service.dto;

public record GameTeamScore(
        Long gameId,
        Long teamInstanceId,
        AbstractScore score
) {
}
