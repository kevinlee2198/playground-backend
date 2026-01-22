package com.wilton.playground.core.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.core.controller.dto.CreateGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.CreateGameResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.DeleteGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.DeleteGameResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.EndGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.EndGameResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.GameFilterInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.GameSortInputGraphQLDto;
import com.wilton.playground.core.controller.dto.IndividualParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.LivestreamGraphQLDto;
import com.wilton.playground.core.controller.dto.StartGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.StartGameResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateGameResponseGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.Livestream;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.LivestreamService;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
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
    private final GameParticipantService gameParticipantService;
    private final GameLifecycleService gameLifecycleService;
    private final LivestreamService livestreamService;
    private final ConversionService conversionService;

    @Autowired
    public GameController(
            GameService gameService,
            GameParticipantService gameParticipantService,
            GameLifecycleService gameLifecycleService,
            LivestreamService livestreamService,
            ConversionService conversionService) {
        this.gameService = gameService;
        this.gameParticipantService = gameParticipantService;
        this.gameLifecycleService = gameLifecycleService;
        this.livestreamService = livestreamService;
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
        Sort springSort = GraphQLScrollUtil.buildSort(sort).and(Sort.by("id"));

        // 2. Setup Scroll Position & Limit
        ScrollPosition position = GraphQLScrollUtil.defaultScrollPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        // 3. Fetch Data
        Window<Game> gamesWindow = gameService.getGames(
                conversionService.convert(input, QueryGameRequest.class),
                new Scrollable(position, limit, springSort),
                playgroundPrincipal);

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
    public CreateGameResponseGraphQLDto createGame(
            @Argument CreateGameInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        Game game =
                gameService.createGame(conversionService.convert(input, CreateGameRequest.class), playgroundPrincipal);
        CreateGameResponseGraphQLDto response = new CreateGameResponseGraphQLDto();
        response.setGame(conversionService.convert(game, GameGraphQLDto.class));
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public UpdateGameResponseGraphQLDto updateGame(
            @Argument UpdateGameInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        Game game =
                gameService.updateGame(conversionService.convert(input, UpdateGameRequest.class), playgroundPrincipal);
        UpdateGameResponseGraphQLDto response = new UpdateGameResponseGraphQLDto();
        response.setGame(conversionService.convert(game, GameGraphQLDto.class));
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public DeleteGameResponseGraphQLDto deleteGame(
            @Argument DeleteGameInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        gameService.deleteGame(input.id(), playgroundPrincipal);
        DeleteGameResponseGraphQLDto response = new DeleteGameResponseGraphQLDto();
        response.setId(input.id());
        return response;
    }

    @SchemaMapping(typeName = "Game", field = "participants")
    public Window<GameParticipantGraphQLDto> participants(
            GameGraphQLDto game,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {

        // 1. Decode the cursor (or start at the beginning)
        ScrollPosition position = GraphQLScrollUtil.defaultScrollPosition(subrange);

        // 2. Determine how many to fetch (default to 10 if not specified)
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        // 3. Define the Sort
        Sort sort = Sort.by("id").ascending();

        Scrollable scrollable = new Scrollable(position, limit, sort);

        // 4. Fetch the Window
        if (SportType.ParticipationType.TEAM == game.getSportSubtype().getParticipationType()) {
            Window<TeamInstance> teamInstances =
                    gameParticipantService.getTeamInstancesByGameId(game.getId(), scrollable);
            return teamInstances.map(
                    teamInstance -> conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class));
        } else {
            Window<IndividualParticipant> individuals =
                    gameParticipantService.getIndividualParticipantsByGameId(game.getId(), scrollable);
            return individuals.map(i -> conversionService.convert(i, IndividualParticipantGraphQLDto.class));
        }
    }

    @SchemaMapping(typeName = "Game", field = "livestreams")
    public Window<LivestreamGraphQLDto> livestreams(
            GameGraphQLDto game,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {

        // 1. Decode the cursor (or start at the beginning)
        ScrollPosition position = subrange.position().orElse(ScrollPosition.offset());

        // 2. Determine how many to fetch (default to 10 if not specified)
        Limit limit = Limit.of(subrange.count().orElse(10));

        // 3. Define the Sort
        Sort sort = Sort.by("id").ascending();

        // 4. Fetch the Window
        // Note: You might want to move this call into a Service wrapper
        // if you need to convert Domain -> DTO, but Spring GraphQL can
        // often handle the Window mapping automatically if types align.
        Window<Livestream> livestreams = livestreamService.getLivestreamsForGame(
                game.getId(), new Scrollable(position, limit, sort), playgroundPrincipal);
        return livestreams.map(teamInstance -> conversionService.convert(teamInstance, LivestreamGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public StartGameResponseGraphQLDto startGame(
            @Argument StartGameInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        Instant startDate = Objects.requireNonNullElse(input.startDate(), Instant.now());
        Game game = gameLifecycleService.startGame(input.id(), startDate, playgroundPrincipal);
        StartGameResponseGraphQLDto response = new StartGameResponseGraphQLDto();
        response.setGame(conversionService.convert(game, GameGraphQLDto.class));
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public EndGameResponseGraphQLDto endGame(
            @Argument EndGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        Instant endDate = Objects.requireNonNullElse(input.endDate(), Instant.now());
        Game game = gameLifecycleService.endGame(input.id(), endDate, playgroundPrincipal);
        EndGameResponseGraphQLDto response = new EndGameResponseGraphQLDto();
        response.setGame(conversionService.convert(game, GameGraphQLDto.class));
        return response;
    }
}
