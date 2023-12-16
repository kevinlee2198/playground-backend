package com.wilton.playground.statistic.service.basketball;

import com.wilton.playground.domain.statistic.basketball.BasketballBoxScore;
import com.wilton.playground.statistic.service.basketball.dto.BasketballBoxScoreSaveRequest;
import com.wilton.playground.statistic.service.basketball.dto.BasketballGameScore;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Set;

public interface BasketballBoxScoreService {
    /**
     * Get basketball box score models by both games and players
     * Only one of gameIds and playerIds can be null
     *
     * @param gameIds   if null, method will only consider playerIds, otherwise will query for stats in the games
     * @param playerIds if null, method will only consider gameIds, otherwise will query for the stats for the players
     * @param pageable  the page of data to query for
     * @return a page of box scores matching the gameIds and playerIds
     */
    Page<BasketballBoxScore> getBoxScores(List<Long> gameIds, List<Long> playerIds, Pageable pageable);


    /**
     * Updates a basketball box score model and creates a new one if does not exist
     *
     * @param saveRequest basketball box to save
     * @return saved basketball box score
     */
    BasketballBoxScore saveBoxScore(BasketballBoxScoreSaveRequest saveRequest);

    /**
     * Deletes box scores from all player + game combinations
     * Only one of gameIds and playerIds can be null
     *
     * @param gameIds   if null, method will delete for designated players for all games
     * @param playerIds if null, method will delete all stats for specified games
     */
    void deleteBoxScores(Set<Long> gameIds, Set<Long> playerIds);

    /**
     * Gets the scores of the specified games
     *
     * @param gameIds the game IDs to get the scores for
     * @return the scores of the specified games
     */
    Set<BasketballGameScore> getScores(Set<Long> gameIds);
}
