package com.wilton.playground.api.graphql.game.service;

import com.wilton.playground.api.graphql.game.dto.GameGraphQLDto;
import com.wilton.playground.domain.game.Game;

public interface GameGraphQLConversionService {
    /**
     * Convert a game to the graphql response object
     * @param game the game to be convered
     * @return converted game
     */
    GameGraphQLDto convert(Game game);
}
