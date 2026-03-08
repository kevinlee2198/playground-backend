package com.wilton.playground.core.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.controller.dto.error.GameNotFoundError;
import com.wilton.playground.common.controller.dto.error.InvalidDateRangeError;
import com.wilton.playground.common.controller.dto.error.InvalidGameStatusTransitionError;
import com.wilton.playground.common.controller.dto.error.InvalidSportConfigError;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.core.controller.dto.CreateGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.CreateGameResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.DeleteGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.DeleteGameResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.EndGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.EndGameResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.FinalizeGameResultsInputGraphQLDto;
import com.wilton.playground.core.controller.dto.FinalizeGameResultsResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.GameFilterInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.GameSortInputGraphQLDto;
import com.wilton.playground.core.controller.dto.IndividualParticipantGraphQLDto;
import com.wilton.playground.core.controller.dto.LivestreamGraphQLDto;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.controller.dto.StartGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.StartGameResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.controller.dto.UnfinalizeGameResultsInputGraphQLDto;
import com.wilton.playground.core.controller.dto.UnfinalizeGameResultsResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateGameResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.ViewerFriendPlayersGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.BasketballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.FootballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.TennisGameMetadataGraphQLDto;
import com.wilton.playground.core.domain.BasketballGameMetadata;
import com.wilton.playground.core.domain.FootballGameMetadata;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMetadataEntity;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.Livestream;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.TennisGameMetadata;
import com.wilton.playground.core.service.FriendsActivityFeedService;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.LivestreamService;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import com.wilton.playground.core.service.dto.ViewerFriendPlayersResult;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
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
    private final GameMetadataService gameMetadataService;
    private final FriendsActivityFeedService friendsActivityFeedService;
    private final ConversionService conversionService;

    @Autowired
    public GameController(
            GameService gameService,
            GameParticipantService gameParticipantService,
            GameLifecycleService gameLifecycleService,
            LivestreamService livestreamService,
            GameMetadataService gameMetadataService,
            FriendsActivityFeedService friendsActivityFeedService,
            ConversionService conversionService) {
        this.gameService = gameService;
        this.gameParticipantService = gameParticipantService;
        this.gameLifecycleService = gameLifecycleService;
        this.livestreamService = livestreamService;
        this.gameMetadataService = gameMetadataService;
        this.friendsActivityFeedService = friendsActivityFeedService;
        this.conversionService = conversionService;
    }

    @QueryMapping
    public GameGraphQLDto game(@Argument Long id, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Game game = gameService.getGameStrict(id, principal);
        return toGameGraphQLDto(game);
    }

    @QueryMapping
    public Window<GameGraphQLDto> games(
            @Argument GameFilterInputGraphQLDto input,
            @Argument List<GameSortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {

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
                principal);

        // 4. Convert to DTO
        return gamesWindow.map(this::toGameGraphQLDto);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createGame(
            @Argument CreateGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Game game = gameService.createGame(conversionService.convert(input, CreateGameRequest.class), principal);
            CreateGameResponseGraphQLDto response = new CreateGameResponseGraphQLDto();
            response.setGame(toGameGraphQLDto(game));
            return response;
        } catch (IllegalArgumentException e) {
            return new InvalidSportConfigError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateGame(
            @Argument UpdateGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Game game = gameService.updateGame(conversionService.convert(input, UpdateGameRequest.class), principal);
            UpdateGameResponseGraphQLDto response = new UpdateGameResponseGraphQLDto();
            response.setGame(toGameGraphQLDto(game));
            return response;
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (IllegalArgumentException e) {
            return new InvalidSportConfigError(e.getMessage());
        } catch (IllegalStateException e) {
            return new InvalidDateRangeError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object deleteGame(
            @Argument DeleteGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            gameService.deleteGame(input.id(), principal);
            DeleteGameResponseGraphQLDto response = new DeleteGameResponseGraphQLDto();
            response.setId(input.id());
            return response;
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        }
    }

    @SchemaMapping(typeName = "Game", field = "participants")
    public Window<GameParticipantGraphQLDto> participants(
            GameGraphQLDto game, ScrollSubrange subrange, @AuthenticationPrincipal PlaygroundPrincipal principal) {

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
                    gameParticipantService.getTeamInstancesByGameId(game.getId(), scrollable, principal);
            return teamInstances.map(teamInstance -> {
                TeamInstanceGraphQLDto dto = conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
                dto.setSportType(game.getSportType());
                return dto;
            });
        } else {
            Window<IndividualParticipant> individuals =
                    gameParticipantService.getIndividualParticipantsByGameId(game.getId(), scrollable, principal);
            return individuals.map(i -> {
                IndividualParticipantGraphQLDto dto =
                        conversionService.convert(i, IndividualParticipantGraphQLDto.class);
                dto.setSportType(game.getSportType());
                return dto;
            });
        }
    }

    @BatchMapping(typeName = "Game", field = "metadata")
    public Map<GameGraphQLDto, Object> gameMetadata(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<GameGraphQLDto, Object> result = new HashMap<>();
        games.stream()
                .collect(Collectors.groupingBy(GameGraphQLDto::getSportType))
                .forEach((sportType, gamesForSport) -> {
                    List<Long> gameIds =
                            gamesForSport.stream().map(GameGraphQLDto::getId).toList();
                    Scrollable scrollable =
                            new Scrollable(ScrollPosition.offset(), Limit.of(gameIds.size()), Sort.by("id"));
                    Map<Long, GameMetadataEntity> metadataById =
                            gameMetadataService.getGameMetadata(gameIds, sportType, scrollable).getContent().stream()
                                    .collect(Collectors.toMap(GameMetadataEntity::getId, Function.identity()));
                    for (GameGraphQLDto game : gamesForSport) {
                        GameMetadataEntity metadata = metadataById.get(game.getId());
                        result.put(game, metadata != null ? convertGameMetadata(metadata) : null);
                    }
                });
        return result;
    }

    @BatchMapping(typeName = "Game", field = "viewerFriendPlayers")
    public Map<GameGraphQLDto, ViewerFriendPlayersGraphQLDto> viewerFriendPlayers(
            List<GameGraphQLDto> games, @ContextValue PlaygroundPrincipal principal) {
        if (principal == null) {
            ViewerFriendPlayersGraphQLDto empty = new ViewerFriendPlayersGraphQLDto(List.of(), 0);
            return games.stream().collect(Collectors.toMap(Function.identity(), g -> empty));
        }

        List<Long> gameIds = games.stream().map(GameGraphQLDto::getId).toList();

        Map<Long, ViewerFriendPlayersResult> friendPlayersByGame =
                friendsActivityFeedService.findViewerFriendPlayersForGames(gameIds, principal);

        ViewerFriendPlayersGraphQLDto empty = new ViewerFriendPlayersGraphQLDto(List.of(), 0);
        return games.stream().collect(Collectors.toMap(Function.identity(), game -> {
            ViewerFriendPlayersResult result = friendPlayersByGame.get(game.getId());
            if (result == null) {
                return empty;
            }
            List<PlayerGraphQLDto> nodes = result.players().stream()
                    .map(p -> conversionService.convert(p, PlayerGraphQLDto.class))
                    .toList();
            return new ViewerFriendPlayersGraphQLDto(nodes, result.totalCount());
        }));
    }

    private Object convertGameMetadata(GameMetadataEntity metadata) {
        return switch (metadata) {
            case BasketballGameMetadata m -> conversionService.convert(m, BasketballGameMetadataGraphQLDto.class);
            case TennisGameMetadata m -> conversionService.convert(m, TennisGameMetadataGraphQLDto.class);
            case FootballGameMetadata m -> conversionService.convert(m, FootballGameMetadataGraphQLDto.class);
        };
    }

    @SchemaMapping(typeName = "Game", field = "livestreams")
    public Window<LivestreamGraphQLDto> livestreams(
            GameGraphQLDto game, ScrollSubrange subrange, @AuthenticationPrincipal PlaygroundPrincipal principal) {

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
        Window<Livestream> livestreams =
                livestreamService.getLivestreamsForGame(game.getId(), new Scrollable(position, limit, sort), principal);
        return livestreams.map(teamInstance -> conversionService.convert(teamInstance, LivestreamGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object startGame(
            @Argument StartGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Instant startDate = Objects.requireNonNullElse(input.startDate(), Instant.now());
            Game game = gameLifecycleService.startGame(input.id(), startDate, principal);
            StartGameResponseGraphQLDto response = new StartGameResponseGraphQLDto();
            response.setGame(toGameGraphQLDto(game));
            return response;
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (InvalidGameStatusTransitionException e) {
            return new InvalidGameStatusTransitionError(e.getMessage(), e.getCurrentStatus());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object endGame(
            @Argument EndGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Instant endDate = Objects.requireNonNullElse(input.endDate(), Instant.now());
            Game game = gameLifecycleService.endGame(input.id(), endDate, principal);
            EndGameResponseGraphQLDto response = new EndGameResponseGraphQLDto();
            response.setGame(toGameGraphQLDto(game));
            return response;
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (InvalidGameStatusTransitionException e) {
            return new InvalidGameStatusTransitionError(e.getMessage(), e.getCurrentStatus());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object finalizeGameResults(
            @Argument FinalizeGameResultsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        try {
            Game game = gameLifecycleService.finalizeGameResults(input.id(), playgroundPrincipal);
            FinalizeGameResultsResponseGraphQLDto response = new FinalizeGameResultsResponseGraphQLDto();
            response.setGame(toGameGraphQLDto(game));
            return response;
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object unfinalizeGameResults(
            @Argument UnfinalizeGameResultsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        try {
            Game game = gameLifecycleService.unfinalizeGameResults(input.id(), playgroundPrincipal);
            UnfinalizeGameResultsResponseGraphQLDto response = new UnfinalizeGameResultsResponseGraphQLDto();
            response.setGame(toGameGraphQLDto(game));
            return response;
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        }
    }

    /**
     * Converts a Game entity to a GameGraphQLDto, populating the sportSubtype
     * from the game metadata service.
     */
    private GameGraphQLDto toGameGraphQLDto(Game game) {
        GameGraphQLDto dto = conversionService.convert(game, GameGraphQLDto.class);
        dto.setSportSubtype(gameMetadataService.getSubtype(game));
        return dto;
    }
}
