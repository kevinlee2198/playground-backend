package com.wilton.playground.core.controller;

import com.wilton.playground.common.controller.dto.error.GameNotFoundError;
import com.wilton.playground.common.controller.dto.error.InvalidDateRangeError;
import com.wilton.playground.common.controller.dto.error.InvalidGameStatusTransitionError;
import com.wilton.playground.common.controller.dto.error.InvalidSportConfigError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.SecurityUtil;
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
import com.wilton.playground.core.controller.dto.GameSortFieldInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameSortInputGraphQLDto;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.controller.dto.StartGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.StartGameResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.UnfinalizeGameResultsInputGraphQLDto;
import com.wilton.playground.core.controller.dto.UnfinalizeGameResultsResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateGameResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.ViewerFollowingPlayersGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.baseball.BaseballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.basketball.BasketballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.football.FootballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.pickleball.PickleballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.tennis.TennisGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.volleyball.VolleyballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.sport.BaseballGameMetadata;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.domain.sport.FootballGameMetadata;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.domain.sport.PickleballGameMetadata;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.domain.sport.VolleyballGameMetadata;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.GameSearchResult;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import com.wilton.playground.core.service.dto.ViewerFollowingPlayersResult;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.service.BlockedUserContext;
import graphql.relay.Edge;
import graphql.schema.DataFetchingEnvironment;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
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
    private final GameLifecycleService gameLifecycleService;
    private final GameMetadataService gameMetadataService;
    private final FollowingActivityFeedService followingActivityFeedService;
    private final ConversionService conversionService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @Autowired
    public GameController(
            GameService gameService,
            GameLifecycleService gameLifecycleService,
            GameMetadataService gameMetadataService,
            FollowingActivityFeedService followingActivityFeedService,
            ConversionService conversionService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory) {
        this.gameService = gameService;
        this.gameLifecycleService = gameLifecycleService;
        this.gameMetadataService = gameMetadataService;
        this.followingActivityFeedService = followingActivityFeedService;
        this.conversionService = conversionService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
    }

    @QueryMapping
    public GameGraphQLDto game(@Argument Long id, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        if (principal == null) {
            principal = SecurityUtil.getAnonymousUser();
        }
        Game game = gameService.getGameStrict(id, principal);
        return gameGraphQLDtoFactory.create(game);
    }

    @QueryMapping
    public Window<GameGraphQLDto> games(
            @Argument @Valid GameFilterInputGraphQLDto input,
            @Argument List<GameSortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {

        if (input == null) {
            input = GameFilterInputGraphQLDto.empty();
        }

        if (sort != null) {
            for (GameSortInputGraphQLDto s : sort) {
                if (s.field() == GameSortFieldInputGraphQLDto.DISTANCE && input.nearLocation() == null) {
                    throw new IllegalArgumentException("DISTANCE sort requires nearLocation filter");
                }
            }
        }

        Window<GameSearchResult> searchWindow = gameService.getGames(
                conversionService.convert(input, QueryGameRequest.class),
                sort,
                subrange,
                principal,
                blockedUserContext);

        List<Long> gameIds = searchWindow.stream().map(GameSearchResult::id).toList();
        Map<Long, Game> gameById = gameService
                .getGames(Set.copyOf(gameIds), Scrollable.ofSize(gameIds.size()), principal, blockedUserContext)
                .stream()
                .collect(Collectors.toMap(Game::getId, Function.identity()));

        // 4. Map back preserving cursor order — filter out games not found
        List<Game> loadedGames = gameById.values().stream().toList();
        Map<Long, GameGraphQLDto> dtoById = gameGraphQLDtoFactory.createMap(loadedGames);

        List<GameSearchResult> searchContent = searchWindow.getContent();
        List<GameGraphQLDto> orderedDtos = new ArrayList<>();
        List<Integer> keptIndices = new ArrayList<>();
        for (int i = 0; i < searchContent.size(); i++) {
            GameSearchResult result = searchContent.get(i);
            GameGraphQLDto dto = dtoById.get(result.id());
            if (dto == null) {
                continue;
            }
            dto.setDistance(result.distance());
            orderedDtos.add(dto);
            keptIndices.add(i);
        }

        boolean hasNext = searchWindow.hasNext();
        return Window.from(orderedDtos, index -> searchWindow.positionAt(keptIndices.get(index)), hasNext);
    }

    @SchemaMapping(typeName = "GameEdge", field = "distance")
    public Double edgeDistance(DataFetchingEnvironment env) {
        Object source = env.getSource();
        if (source instanceof Edge<?> edge && edge.getNode() instanceof GameGraphQLDto dto) {
            return dto.getDistance();
        }
        return null;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createGame(
            @Argument CreateGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Game game = gameService.createGame(conversionService.convert(input, CreateGameRequest.class), principal);
            return new CreateGameResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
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
            return new UpdateGameResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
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
            return new DeleteGameResponseGraphQLDto(input.id());
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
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
                    Scrollable scrollable = Scrollable.ofSize(gameIds.size());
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

    @BatchMapping(typeName = "Game", field = "viewerFollowingPlayers")
    public Map<GameGraphQLDto, ViewerFollowingPlayersGraphQLDto> viewerFollowingPlayers(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        if (principal == null) {
            ViewerFollowingPlayersGraphQLDto empty = new ViewerFollowingPlayersGraphQLDto(List.of(), 0);
            return games.stream().collect(Collectors.toMap(Function.identity(), g -> empty));
        }

        List<Long> gameIds = games.stream().map(GameGraphQLDto::getId).toList();

        Map<Long, ViewerFollowingPlayersResult> followingPlayersByGame =
                followingActivityFeedService.findViewerFollowingPlayersForGames(gameIds, principal);

        ViewerFollowingPlayersGraphQLDto empty = new ViewerFollowingPlayersGraphQLDto(List.of(), 0);
        return games.stream().collect(Collectors.toMap(Function.identity(), game -> {
            ViewerFollowingPlayersResult result = followingPlayersByGame.get(game.getId());
            if (result == null) {
                return empty;
            }
            List<PlayerGraphQLDto> nodes = result.players().stream()
                    .map(p -> conversionService.convert(p, PlayerGraphQLDto.class))
                    .toList();
            return new ViewerFollowingPlayersGraphQLDto(nodes, result.totalCount());
        }));
    }

    private Object convertGameMetadata(GameMetadataEntity metadata) {
        return switch (metadata) {
            case BaseballGameMetadata m -> conversionService.convert(m, BaseballGameMetadataGraphQLDto.class);
            case BasketballGameMetadata m -> conversionService.convert(m, BasketballGameMetadataGraphQLDto.class);
            case TennisGameMetadata m -> conversionService.convert(m, TennisGameMetadataGraphQLDto.class);
            case FootballGameMetadata m -> conversionService.convert(m, FootballGameMetadataGraphQLDto.class);
            case PickleballGameMetadata m -> conversionService.convert(m, PickleballGameMetadataGraphQLDto.class);
            case VolleyballGameMetadata m -> conversionService.convert(m, VolleyballGameMetadataGraphQLDto.class);
        };
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object startGame(
            @Argument StartGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Instant startDate = Objects.requireNonNullElse(input.startDate(), Instant.now());
            Game game = gameLifecycleService.startGame(input.id(), startDate, principal);
            return new StartGameResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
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
            return new EndGameResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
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
            return new FinalizeGameResultsResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (InvalidGameStatusTransitionException e) {
            return new InvalidGameStatusTransitionError(e.getMessage(), e.getCurrentStatus());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object unfinalizeGameResults(
            @Argument UnfinalizeGameResultsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        try {
            Game game = gameLifecycleService.unfinalizeGameResults(input.id(), playgroundPrincipal);
            return new UnfinalizeGameResultsResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (InvalidGameStatusTransitionException e) {
            return new InvalidGameStatusTransitionError(e.getMessage(), e.getCurrentStatus());
        }
    }
}
