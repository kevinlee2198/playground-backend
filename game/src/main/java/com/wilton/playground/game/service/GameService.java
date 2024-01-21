package com.wilton.playground.game.service;

import com.wilton.playground.domain.game.Game;
import com.wilton.playground.domain.search.AbstractFilter;
import com.wilton.playground.game.search.SearchableGameField;
import com.wilton.playground.game.service.dto.GameEntityGraphAttribute;
import com.wilton.playground.game.service.dto.GameSaveRequest;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface GameService {
    /**
     * Get a game from ID
     * Relationships will be loaded by the behavior specified on the {@link Game} object
     *
     * @param id game ID
     * @return game of interest
     */
    Optional<Game> getGame(Long id);

    /**
     * Get a game from ID
     * Specify what entity fields to load for higher efficiency
     *
     * @param id game ID
     * @param gameEntityGraphAttributes relationships to eagerly load
     * @return game of interest with specified relationships loaded
     */
    Optional<Game> getGame(Long id, Set<GameEntityGraphAttribute> gameEntityGraphAttributes);

    /**
     * Get games based on ids
     * Relationships will be loaded by the behavior specified on the {@link Game} object
     *
     * @param ids game ids
     * @return games of interest
     */
    List<Game> getGames(Set<Long> ids);

    /**
     * Search for games that meet the filter criteria
     *
     * @param filters filters for the games
     * @param gameEntityGraphAttributes entities to eagerly fetch
     * @return games that fit the criteria
     */
    List<Game> queryGames(Set<AbstractFilter<SearchableGameField>> filters, Set<GameEntityGraphAttribute> gameEntityGraphAttributes);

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
