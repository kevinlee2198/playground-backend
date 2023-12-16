package com.wilton.playground.game.service;

import com.wilton.playground.common.domain.search.AbstractFilter;
import com.wilton.playground.game.domain.Game;
import com.wilton.playground.game.domain.search.SearchableGameField;
import com.wilton.playground.game.service.dto.GameSaveRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.Optional;

import static com.wilton.playground.common.game.GameStateConstants.GameState;

public interface GameService {
    /**
     * Get a game from ID
     *
     * @param id game ID
     * @return game of interest
     */
    Optional<Game> getGame(Long id);

    /**
     * Search for games that meet the filter criteria
     *
     * @param filters  the filters to run on the games
     * @param pageable how to page the data
     * @return games of interest
     */
    Page<Game> searchGames(List<AbstractFilter<SearchableGameField>> filters, Pageable pageable);

    /**
     * Saves a game
     * Games can only be saved when they are in the {@link GameState#PENDING} state
     *
     * @param principal       user who is saving the game
     * @param gameSaveRequest game to be saved
     * @return saved game
     */
    Game saveGame(Jwt principal, GameSaveRequest gameSaveRequest);

    /**
     * Delete a game
     *
     * @param principal user who is deleting the game
     * @param id        game id
     */
    void deleteGame(Jwt principal, Long id);
}
