package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.controller.dto.GameSortInputGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.GameSearchResult;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.query.ScrollSubrange;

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
     * Get a game from ID
     *
     * @param id game ID
     * @param principal the user making the request
     * @return game of interest
     * @throws ResourceNotFoundException if game cannot be found
     */
    Game getGameStrict(Long id, PlaygroundPrincipal principal) throws ResourceNotFoundException;

    /**
     * The {@code game:read} check of {@link #getGame}, without throwing.
     *
     * @param game an already loaded game
     * @param principal the viewer; {@code null} is anonymous
     * @return whether the viewer may read the game
     */
    boolean isReadable(Game game, PlaygroundPrincipal principal);

    /**
     * Get games from IDs, applying visibility-based authorization filtering.
     * PRIVATE games are excluded unless the viewer is a manager, participant, or invitee.
     *
     * @param ids game IDs
     * @param scrollable scrollable
     * @param principal the user making the request
     * @param blockedUserContext blocked user context for the current request
     * @return games of interest (filtered by authorization)
     */
    Window<Game> getGames(
            Set<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext);

    Window<GameSearchResult> getGames(
            QueryGameRequest request,
            List<GameSortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    Game createGame(CreateGameRequest request, PlaygroundPrincipal principal);

    /**
     * Saves a game
     * Games can only be saved when they are in the {@link GameStatus#SCHEDULED} state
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
