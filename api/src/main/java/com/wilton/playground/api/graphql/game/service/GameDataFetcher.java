package com.wilton.playground.api.graphql.game.service;

import com.wilton.playground.api.graphql.game.dto.GameGraphQLDto;
import graphql.execution.DataFetcherResult;
import graphql.schema.DataFetchingEnvironment;

/**
 * GraphQl Data fetcher for the Game entity
 */
public interface GameDataFetcher {
    /**
     * Get a game from db
     * @param id ID of the game
     * @param dfe the data fetching env
     * @return the requested game
     */
    DataFetcherResult<GameGraphQLDto> game(Long id, DataFetchingEnvironment dfe);
}
