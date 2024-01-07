package com.wilton.playground.game.statistic.service.dto;

import com.wilton.playground.common.game.SportType;

import java.util.Set;

/**
 * Score for when a game is scored by points
 * i.e. basketball, football, soccer, etc
 */
public record PointBasedScore(
        Integer score
) implements AbstractScore {
    @Override
    public Set<SportType> getSupportedSports() {
        return Set.of(SportType.BASKETBALL, SportType.FOOTBALL, SportType.BASEBALL);
    }
}
