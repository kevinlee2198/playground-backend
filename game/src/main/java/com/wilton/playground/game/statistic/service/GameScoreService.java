package com.wilton.playground.game.statistic.service;

import com.wilton.playground.game.statistic.service.dto.GameTeamScore;

import java.util.List;
import java.util.Set;

public interface GameScoreService {
    /**
     * Get scores for games
     * @param teamInstanceIds team instance ids
     * @return list of the scores of a team in a game
     */
    List<GameTeamScore> getGameScores(Set<Long> teamInstanceIds);
}
