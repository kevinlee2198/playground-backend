package com.wilton.playground.statistic.service.dto;

import java.util.Set;

public record BasketballGameScore(
        Long gameId,
        Set<BasketballTeamScore> teamScores
) {
}
