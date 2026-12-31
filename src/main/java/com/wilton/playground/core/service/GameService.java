package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameSortInputGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.GameSearchResult;
import com.wilton.playground.core.service.dto.GamesOfFilter;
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

    Optional<Game> getGame(Long id, PlaygroundPrincipal principal, String token);

    Game getGameStrict(Long id, PlaygroundPrincipal principal) throws ResourceNotFoundException;

    Game getGameStrict(Long id, PlaygroundPrincipal principal, String token) throws ResourceNotFoundException;

    boolean isReadable(Game game, PlaygroundPrincipal principal);

    boolean isReadable(Game game, PlaygroundPrincipal principal, boolean linkAccess);

    /**
     * Get games from IDs, applying visibility-based authorization filtering.
     * PRIVATE games are excluded unless the viewer is a manager, participant, or invitee, and so are LINK games,
     * because this form grants no link.
     *
     * @param ids game IDs
     * @param scrollable scrollable
     * @param principal the user making the request
     * @return games of interest (filtered by authorization)
     */
    Window<Game> getGames(Set<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal);

    Window<Game> getGames(
            Set<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal, Set<Long> linkGrantedGameIds);

    /**
     * The season's games that {@code principal} may read, filtered before the page is cut. Says nothing about the right
     * to read the season itself.
     */
    Window<Game> getGamesOfSeason(
            Long seasonId, GamesOfFilter filter, Scrollable scrollable, PlaygroundPrincipal principal);

    /**
     * The group's games, private ones included, filtered before the page is cut. Only for somebody who may read the
     * group: they may open all of its games.
     */
    Window<Game> getGamesOfGroup(Long groupId, GamesOfFilter filter, Scrollable scrollable);

    /**
     * The games of these seasons starting from {@code from} to {@code to}, both included, that {@code principal} may
     * read, in order of start. Says nothing about the right to read the seasons themselves.
     */
    List<Game> getGamesOfSeasons(Collection<Long> seasonIds, Instant from, Instant to, PlaygroundPrincipal principal);

    Set<Long> findLinkedGameIds(Collection<String> tokens);

    /** The planned games for anyone with the link among these, for a visitor: they do not learn who is in them. */
    Set<Long> findGamesWithoutNamesAmong(Collection<Long> gameIds, PlaygroundPrincipal viewer);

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
