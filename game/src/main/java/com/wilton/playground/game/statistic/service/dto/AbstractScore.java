package com.wilton.playground.game.statistic.service.dto;

import com.wilton.playground.common.game.SportType;

import java.util.Set;

/**
 * How a game is scored
 * In basketball it would be a simple number for points
 * In tennis it would be the game count - 6-1, 5-7, 3-1 - 30:15
 * In track it would be the seconds it took to run
 */
public interface AbstractScore {
    Set<SportType> getSupportedSports();

    Object score();
}
