package com.wilton.playground.game.statistic.service;

import com.wilton.playground.domain.statistic.basketball.BasketballBoxScore;
import com.wilton.playground.game.statistic.service.dto.BasketballBoxScoreSaveRequest;

import java.util.List;
import java.util.Set;

public interface BasketballBoxScoreService {
    /**
     * Get basketball box scores by both games and players
     * Only one of gameIds and playerIds can be null
     *
     * @param gameIds   if null, method will only consider playerIds, otherwise will query for stats in the games
     * @param playerIds if null, method will only consider gameIds, otherwise will query for the stats for the players
     * @return a page of box scores matching the gameIds and playerIds
     */
    List<BasketballBoxScore> getBoxScores(List<Long> gameIds, List<Long> playerIds);

    /**
     * Updates a basketball box score and creates a new one if does not exist
     *
     * @param saveRequest basketball box score to save
     * @return saved basketball box score
     */
    BasketballBoxScore saveBoxScore(BasketballBoxScoreSaveRequest saveRequest);

    /**
     * Updates basketball box scores and creates a new ones if does not exist
     *
     * @param saveRequest basketball box scores to save
     * @return saved basketball box scores
     */
    List<BasketballBoxScore> saveBoxScores(Set<BasketballBoxScoreSaveRequest> saveRequest);

    /**
     * Deletes box scores from all player + game combinations
     * Only one of gameIds and playerIds can be null
     *
     * @param gameIds   if null, method will delete for designated players for all games
     * @param playerIds if null, method will delete all stats for specified games
     */
    void deleteBoxScores(Set<Long> gameIds, Set<Long> playerIds);
}
