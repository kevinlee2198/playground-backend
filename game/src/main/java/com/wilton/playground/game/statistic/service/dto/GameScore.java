package com.wilton.playground.game.statistic.service.dto;

import java.util.List;

public record GameScore(
        Long gameId,
        List<TeamScore> teamScores
) {
}
