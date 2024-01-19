package com.wilton.playground.game.statistic.service.dto;

import com.wilton.playground.common.game.SportType;

/**
 * Information needed to get the score for a game
 */
public record GameScoreId(
        Long id,
        SportType sportType
) {
}
