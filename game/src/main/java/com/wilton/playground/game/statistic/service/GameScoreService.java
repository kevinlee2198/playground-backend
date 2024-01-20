package com.wilton.playground.game.statistic.service;

import com.wilton.playground.game.statistic.service.dto.GameScoreId;
import com.wilton.playground.game.statistic.service.dto.TeamScore;

import java.util.List;
import java.util.Map;
import java.util.Set;

public interface GameScoreService {
    /**
     * Get scores for games
     * @param gameScoreIds identifiers for the games
     * @return mapping of scores to each game
     */
    Map<GameScoreId, List<TeamScore>> getGameScores(Set<GameScoreId> gameScoreIds);
}
