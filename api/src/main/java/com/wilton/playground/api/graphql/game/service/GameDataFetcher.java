package com.wilton.playground.api.graphql.game.service;

import com.wilton.playground.api.graphql.game.dto.GameGraphQLDto;

/**
 * GraphQl Data fetcher for the Game entity
 */
public interface GameDataFetcher {
    /**
     * Get a game from db
     * @param id ID of the game
     * @return the requested game
     */
    GameGraphQLDto game(Long id);
}
