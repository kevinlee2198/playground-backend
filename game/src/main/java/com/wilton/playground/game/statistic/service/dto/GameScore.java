package com.wilton.playground.game.statistic.service.dto;

import java.util.Set;

public record GameScore(
        Long gameId,
        Set<TeamScore> teamScores
) {
}
