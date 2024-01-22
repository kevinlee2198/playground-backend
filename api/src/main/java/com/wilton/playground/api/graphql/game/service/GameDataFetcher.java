package com.wilton.playground.api.graphql.game.service;

import com.wilton.playground.api.graphql.game.dto.GameGraphQLDto;
import com.wilton.playground.api.graphql.game.dto.QueryGameInput;
import graphql.relay.Connection;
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
    GameGraphQLDto game(Long id, DataFetchingEnvironment dfe);

    /**
     * Query games form db
     * @param input query input for games
     * @param dfe the data fetching env
     * @return game connection
     */
    Connection<GameGraphQLDto> games(QueryGameInput input, DataFetchingEnvironment dfe);
}
