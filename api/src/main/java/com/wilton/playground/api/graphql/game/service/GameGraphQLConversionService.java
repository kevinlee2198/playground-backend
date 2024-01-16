package com.wilton.playground.api.graphql.game.service;

import com.wilton.playground.api.graphql.game.dto.GameGraphQLDto;
import com.wilton.playground.api.graphql.game.dto.SaveGameInput;
import com.wilton.playground.api.graphql.game.dto.SaveGameResponse;
import com.wilton.playground.domain.game.Game;
import com.wilton.playground.game.service.dto.GameSaveRequest;

public interface GameGraphQLConversionService {
    /**
     * Convert a game to the graphql response object
     * @param game the game to be converted
     * @return converted game
     */
    GameGraphQLDto convert(Game game);

    /**
     * Convert a graphql save game input to an internal game save request
     * @param saveGameInput game information to save
     * @return converted game save request
     */
    GameSaveRequest convert(SaveGameInput saveGameInput);

    /**
     * Convert a game to the graphql save game response object
     * @param game the game to be converted
     * @return converted game
     */
    SaveGameResponse convertToSaveGameResponse(Game game);
}
