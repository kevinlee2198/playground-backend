package com.wilton.playground.api.game.service;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.domain.game.Game;
import org.springframework.data.domain.Page;
import org.springframework.security.oauth2.jwt.Jwt;

public interface GameApiService {
    /**
     * Get a game from ID
     *
     * @param id game ID
     * @return game of interest
     * @throws ResourceNotFoundException if cannot find game with the specified id
     */
    GameDto.Response.Full getGame(Long id);

    /**
     * Create a new game
     *
     * @param principal user who is creating the game
     * @param request   must be a specific sport type
     * @return the game that was saved
     */
    GameDto.Response.Full createNewGame(Jwt principal, GameDto.Request.Save request);

    /**
     * Saves a game
     *
     * @param principal user who is creating the game
     * @param id        id of the game to be saved
     * @param request   game to be saved - must be a specific sport type
     * @return the game that was saved
     */
    GameDto.Response.Full saveGame(Jwt principal, Long id, GameDto.Request.Save request);

    /**
     * Delete a game
     *
     * @param principal user who is deleting a game
     * @param id        game id
     */
    void deleteGame(Jwt principal, Long id);

    /**
     * Adds score and livestream data to games
     * @param game the game
     * @return full api response of the game
     */
    GameDto.Response.Full addAdditionalGameInformation(Game game);

    /**
     * Adds score and livestream data to games
     * @param games page of games
     * @return page of the full api responses
     */
    Page<GameDto.Response.Full> addAdditionalGameInformation(Page<Game> games);
}
