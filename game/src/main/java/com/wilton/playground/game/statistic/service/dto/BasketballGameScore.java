package com.wilton.playground.game.statistic.service.dto;

import java.util.Set;

public record BasketballGameScore(
        Long gameId,
        Set<BasketballTeamScore> teamScores
) {
}
