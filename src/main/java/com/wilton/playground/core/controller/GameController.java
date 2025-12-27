package com.wilton.playground.core.controller;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.core.controller.dto.EndGameGraphQLDto;
import com.wilton.playground.core.controller.dto.EndGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameFilterInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameSortInputGraphQLDto;
import com.wilton.playground.core.controller.dto.SaveGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.StartGameGraphQLDto;
import com.wilton.playground.core.controller.dto.StartGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstancesGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.TeamInstanceService;
import com.wilton.playground.core.service.dto.GameSaveRequest;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GameController {
    private final GameService gameService;
    private final TeamInstanceService teamInstanceService;
    private final GameLifecycleService gameLifecycleService;
    private final ConversionService conversionService;

    @Autowired
    public GameController(
            GameService gameService,
            TeamInstanceService teamInstanceService,
            GameLifecycleService gameLifecycleService,
            ConversionService conversionService) {
        this.gameService = gameService;
        this.teamInstanceService = teamInstanceService;
        this.gameLifecycleService = gameLifecycleService;
        this.conversionService = conversionService;
    }

    @QueryMapping
    public GameGraphQLDto game(@Argument Long id, @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        Game game = gameService.getGameStrict(id, playgroundPrincipal);
        return conversionService.convert(game, GameGraphQLDto.class);
    }

    @QueryMapping
    public Window<GameGraphQLDto> games(
            @Argument GameFilterInputGraphQLDto input,
            @Argument List<GameSortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {

        // 1. Build the Sort
        // Default to ID if no sort provided, otherwise use user selection
        Sort springSort = buildSort(sort);

        // 2. Setup Scroll Position & Limit
        ScrollPosition position = subrange.position().orElse(ScrollPosition.offset());
        Limit limit = Limit.of(subrange.count().orElse(20));

        QueryGameRequest queryGameRequest = new QueryGameRequest();
        queryGameRequest.setGameState(input.gameState());
        queryGameRequest.setPlayerId(input.playerId());
        queryGameRequest.setSportType(input.sportType());
        queryGameRequest.setStartAfter(input.startAfter());
        queryGameRequest.setEndBefore(input.endBefore());

        // 3. Fetch Data
        Window<Game> gamesWindow = gameService.getGames(
                queryGameRequest, new Scrollable(position, limit, springSort), playgroundPrincipal);

        // 4. Convert to DTO
        return gamesWindow.map(game -> conversionService.convert(game, GameGraphQLDto.class));
    }

    /**
     * Helper to convert GraphQL input to Spring Data Sort
     */
    private Sort buildSort(List<GameSortInputGraphQLDto> sortInputs) {
        Sort primarySort = Sort.unsorted();

        if (CollectionUtils.isNotEmpty(sortInputs)) {
            for (GameSortInputGraphQLDto input : sortInputs) {
                Sort.Order order =
                        new Sort.Order(input.direction(), input.field().getEntityProperty());
                primarySort = primarySort.and(Sort.by(order));
            }
        }

        // ALWAYS add a tie-breaker (Player ID + Game ID)
        // If you don't do this, pagination will skip rows if multiple players have the same points.
        return primarySort.and(Sort.by("id"));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public GameGraphQLDto saveGame(
            @Argument SaveGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        Game game = gameService.saveGame(conversionService.convert(input, GameSaveRequest.class), playgroundPrincipal);
        return conversionService.convert(game, GameGraphQLDto.class);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Long deleteGame(@Argument Long id, @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        gameService.deleteGame(id, playgroundPrincipal);
        return id;
    }

    @SchemaMapping(typeName = "Game", field = "teamInstances")
    public Window<TeamInstancesGraphQLDto> teamInstances(
            GameGraphQLDto game,
            ScrollSubrange subrange,
            @AuthenticationPrincipal
                    PlaygroundPrincipal
                            playgroundPrincipal) { // Spring automatically captures first/after/last/before here

        // 1. Decode the cursor (or start at the beginning)
        ScrollPosition position = subrange.position().orElse(ScrollPosition.offset());

        // 2. Determine how many to fetch (default to 10 if not specified)
        Limit limit = Limit.of(subrange.count().orElse(10));

        // 3. Define the Sort
        // CRITICAL: For Keyset Pagination to work in Postgres, the sort order must be
        // deterministic. Always include the Primary Key (ID) as the tie-breaker.
        Sort sort = Sort.by("name").ascending().and(Sort.by("id").ascending());

        // 4. Fetch the Window
        // Note: You might want to move this call into a Service wrapper
        // if you need to convert Domain -> DTO, but Spring GraphQL can
        // often handle the Window mapping automatically if types align.
        Window<TeamInstance> teamInstances =
                teamInstanceService.getTeamInstancesByGameId(game.getId(), new Scrollable(position, limit, sort));
        return teamInstances.map(
                teamInstance -> conversionService.convert(teamInstance, TeamInstancesGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public StartGameGraphQLDto startGame(
            @Argument StartGameInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        Instant startDate = Objects.requireNonNullElse(input.startDate(), Instant.now());
        Game game = gameLifecycleService.startGame(input.id(), startDate, playgroundPrincipal);
        StartGameGraphQLDto returnObj = new StartGameGraphQLDto();
        returnObj.setGame(conversionService.convert(game, GameGraphQLDto.class));
        return returnObj;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public EndGameGraphQLDto endGame(
            @Argument EndGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        Instant endDate = Objects.requireNonNullElse(input.endDate(), Instant.now());
        Game game = gameLifecycleService.endGame(input.id(), endDate, playgroundPrincipal);
        EndGameGraphQLDto returnObj = new EndGameGraphQLDto();
        returnObj.setGame(conversionService.convert(game, GameGraphQLDto.class));
        return returnObj;
    }
}
