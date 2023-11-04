package com.wilton.playground.api.game.service;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.api.search.ApiFilter;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;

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
     * Search games given filters
     *
     * @param apiFilters the filters from the api
     * @param pageable the page of data to get
     * @return the searched for games as a summary
     */
    Page<GameDto.Response.Summary> searchGames(List<ApiFilter> apiFilters, Pageable pageable);

    /**
     * Create a new game
     *
     * @param request - must be a specific sport type
     * @return the game that was saved
     */
    GameDto.Response.Full createNewGame(GameDto.Request.Save request);

    /**
     * Saves a game
     *
     * @param id      id of the game to be saved
     * @param request game to be saved - must be a specific sport type
     * @return the game that was saved
     */
    GameDto.Response.Full saveGame(Long id, GameDto.Request.Save request);

    /**
     * Delete a game
     *
     * @param id game id
     */
    void deleteGame(Long id);
}
