package com.wilton.playground.game.service;

import com.wilton.playground.game.domain.Game;
import com.wilton.playground.game.service.dto.GameSaveRequest;

import java.util.List;
import java.util.Optional;
import java.util.Set;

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
     * Get games from IDs
     *
     * @param ids games IDS to get
     * @return games of interest
     */
    List<Game> getGames(Set<Long> ids);

    /**
     * Saves a game
     * Games can only be saved when they are in the {@link GameState#PENDING} state
     *
     * @param gameSaveRequest game to be saved
     * @return saved game
     */
    Game saveGame(GameSaveRequest gameSaveRequest);

    /**
     * Delete a game
     *
     * @param id game id
     */
    void deleteGame(Long id);
}
