package com.wilton.playground.core.service;

import static com.wilton.playground.common.core.GameStateConstants.GameState;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface GameService {
    /**
     * Get a game from ID
     * Relationships will be loaded by the behavior specified on the {@link Game} object
     *
     * @param id game ID
     * @param principal the user making the request
     * @return game of interest
     */
    Optional<Game> getGame(Long id, PlaygroundPrincipal principal);

    /**
     * Get a game from ID. No permission checks are performed
     * Relationships will be loaded by the behavior specified on the {@link Game} object
     *
     * @param id game ID
     * @return game of interest
     */
    Optional<Game> getGame(Long id);

    /**
     * Get a game from ID
     *
     * @param id game ID
     * @param principal the user making the request
     * @return game of interest
     * @throws ResourceNotFoundException if game cannot be found
     */
    Game getGameStrict(Long id, PlaygroundPrincipal principal) throws ResourceNotFoundException;

    /**
     * Get a game from ID. No permission checks are performed
     *
     * @param id game ID
     * @return game of interest
     * @throws ResourceNotFoundException if game cannot be found
     */
    Game getGameStrict(Long id) throws ResourceNotFoundException;

    /**
     * Get games from IDs. No permission checks are performed
     *
     * @param ids game IDs
     * @return games of interest
     */
    List<Game> getGames(Set<Long> ids);

    /**
     * Get games from IDs
     * Relationships will be loaded by the behavior specified on the {@link Game} object
     *
     * @param ids game IDs
     * @param principal the user making the request
     * @return games of interest
     */
    List<Game> getGames(Set<Long> ids, PlaygroundPrincipal principal);

    Window<Game> getGames(QueryGameRequest request, Scrollable scrollable, PlaygroundPrincipal principal);

    Game createGame(CreateGameRequest request, PlaygroundPrincipal principal);

    /**
     * Saves a game
     * Games can only be saved when they are in the {@link GameState#SCHEDULED} state
     *
     * @param request game to be saved
     * @param principal       user who is saving the game
     * @return saved game
     */
    Game updateGame(UpdateGameRequest request, PlaygroundPrincipal principal);

    /**
     * Delete a game
     *
     * @param id game id
     * @param principal user making the request
     * @return the deleted game
     */
    Optional<Game> deleteGame(Long id, PlaygroundPrincipal principal);
}
