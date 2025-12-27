package com.wilton.playground.core.controller;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.core.controller.dto.EndGameGraphQLDto;
import com.wilton.playground.core.controller.dto.EndGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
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
import com.wilton.playground.user.domain.PlaygroundUser;
import java.time.Instant;
import java.util.Objects;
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
    public GameGraphQLDto game(@Argument Long id, @AuthenticationPrincipal PlaygroundUser playgroundUser) {
        Game game = gameService.getGameStrict(id, playgroundUser);
        return conversionService.convert(game, GameGraphQLDto.class);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public GameGraphQLDto saveGame(
            @Argument SaveGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundUser playgroundUser) {
        Game game = gameService.saveGame(conversionService.convert(input, GameSaveRequest.class), playgroundUser);
        return conversionService.convert(game, GameGraphQLDto.class);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Long deleteGame(@Argument Long id, @AuthenticationPrincipal PlaygroundUser playgroundUser) {
        gameService.deleteGame(id, playgroundUser);
        return id;
    }

    @SchemaMapping(typeName = "Game", field = "teamInstances")
    public Window<TeamInstancesGraphQLDto> teamInstances(
            GameGraphQLDto game,
            ScrollSubrange subrange) { // Spring automatically captures first/after/last/before here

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
            @Argument StartGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundUser playgroundUser) {
        Instant startDate = Objects.requireNonNullElse(input.startDate(), Instant.now());
        Game game = gameLifecycleService.startGame(input.id(), startDate, playgroundUser);
        StartGameGraphQLDto returnObj = new StartGameGraphQLDto();
        returnObj.setGame(conversionService.convert(game, GameGraphQLDto.class));
        return returnObj;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public EndGameGraphQLDto endGame(
            @Argument EndGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundUser playgroundUser) {
        Instant endDate = Objects.requireNonNullElse(input.endDate(), Instant.now());
        Game game = gameLifecycleService.endGame(input.id(), endDate, playgroundUser);
        EndGameGraphQLDto returnObj = new EndGameGraphQLDto();
        returnObj.setGame(conversionService.convert(game, GameGraphQLDto.class));
        return returnObj;
    }
}
