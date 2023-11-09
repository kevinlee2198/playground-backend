package com.wilton.playground.statistic.service.basketball.dto;

import java.util.Set;

public record BasketballGameScore(
        Long gameId,
        Set<BasketballTeamScore> teamScores
) {
}
