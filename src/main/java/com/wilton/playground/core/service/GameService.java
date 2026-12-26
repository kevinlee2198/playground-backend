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
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.query.ScrollSubrange;

public interface GameService {
    Optional<Game> getGame(Long id, PlaygroundPrincipal principal);

    Game getGameStrict(Long id, PlaygroundPrincipal principal) throws ResourceNotFoundException;

    Game getGameStrict(Long id, PlaygroundPrincipal principal, String token) throws ResourceNotFoundException;

    boolean isReadable(Game game, PlaygroundPrincipal principal);

    boolean isReadable(Game game, PlaygroundPrincipal principal, boolean linkAccess);

    /**
     * Get games from IDs, applying visibility-based authorization filtering.
     * PRIVATE games are excluded unless the viewer is a manager, participant, or invitee, and so are LOGGED games,
     * because this form grants no link.
     *
     * @param ids game IDs
     * @param scrollable scrollable
     * @param principal the user making the request
     * @param blockedUserContext blocked user context for the current request
     * @return games of interest (filtered by authorization)
     */
    Window<Game> getGames(
            Set<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext);

    Window<Game> getGames(
            Set<Long> ids,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext,
            Set<Long> linkGrantedGameIds);

    /**
     * The season's games that {@code principal} may read, filtered before the page is cut. Says nothing about the right
     * to read the season itself.
     *
     * @param status only games with this status; null for all
     */
    Window<Game> getGamesOfSeason(
            Long seasonId, GameStatus status, Scrollable scrollable, PlaygroundPrincipal principal);

    /**
     * The league's games starting from {@code from} to {@code to}, both included, that {@code principal} may read, in
     * order of start, each with its location. Says nothing about the right to read the league itself.
     */
    List<Game> getGamesOfLeague(Long leagueId, Instant from, Instant to, PlaygroundPrincipal principal);

    Set<Long> findLinkedGameIds(Collection<String> tokens);

    boolean isLinkScoped(QueryGameRequest request, PlaygroundPrincipal principal);

    Window<GameSearchResult> getGames(
            QueryGameRequest request,
            List<GameSortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    Game createGame(CreateGameRequest request, PlaygroundPrincipal principal);

    Game updateGame(UpdateGameRequest request, PlaygroundPrincipal principal);

    Long deleteGame(Long id, PlaygroundPrincipal principal);
}
