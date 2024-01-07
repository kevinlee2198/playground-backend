package com.wilton.playground.api.game.statistic.service;

import com.wilton.playground.api.game.statistic.controller.dto.BasketballBoxScoreDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Set;

public interface BasketballBoxScoreApiService {

    /**
     * Get basketball box score response by both games and players
     * Only one of gameIds and playerIds can be null
     *
     * @param gameIds   if null, method will only consider playerIds, otherwise will query for stats in the games
     * @param playerIds if null, method will only consider gameIds, otherwise will query for the stats for the players
     * @param pageable  the page of data to query for
     * @return a page of box scores matching the gameIds and playerIds
     */
    Page<BasketballBoxScoreDto.Response.Full> getBoxScores(List<Long> gameIds, List<Long> playerIds, Pageable pageable);

    /**
     * Save a box score dto
     *
     * @param request box score dto to save
     * @return saved basketball box score
     */
    BasketballBoxScoreDto.Response.Full saveBasketballBoxScore(BasketballBoxScoreDto.Request.Save request);

    /**
     * Delete box scores for players in certain games
     *
     * @param gameIds   games to delete, not null or empty
     * @param playerIds ids of the players to delete, not null or empty
     */
    void deleteBasketballBoxScore(Set<Long> gameIds, Set<Long> playerIds);

    /**
     * Gets the scores for the specified games
     *
     * @param gameIds games IDs to get the scores for
     * @return the scores for the games
     */
    Set<BasketballBoxScoreDto.Response.GameScore> getBasketballGameScores(Set<Long> gameIds);
}
