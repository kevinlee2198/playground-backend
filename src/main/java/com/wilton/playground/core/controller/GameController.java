package com.wilton.playground.core.controller;

import com.wilton.playground.common.controller.dto.error.GameNotFoundError;
import com.wilton.playground.common.controller.dto.error.GameReadOnlyError;
import com.wilton.playground.common.controller.dto.error.InvalidInputError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;
import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.controller.dto.CancelGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.CancelGameResponseGraphQLDto;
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
import com.wilton.playground.core.controller.dto.GameViewerCanGraphQLDto;
import com.wilton.playground.core.controller.dto.StartGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.StartGameResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.UnfinalizeGameResultsInputGraphQLDto;
import com.wilton.playground.core.controller.dto.UnfinalizeGameResultsResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateGameResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.ViewerFollowingUsersGraphQLDto;
import com.wilton.playground.core.controller.dto.error.InsufficientGameRoleError;
import com.wilton.playground.core.controller.dto.error.InvalidDateRangeError;
import com.wilton.playground.core.controller.dto.error.InvalidGameStatusTransitionError;
import com.wilton.playground.core.controller.dto.error.InvalidSportConfigError;
import com.wilton.playground.core.controller.dto.sport.baseball.BaseballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.basketball.BasketballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.football.FootballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.pickleball.PickleballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.tennis.TennisGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.volleyball.VolleyballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameOrigin;
import com.wilton.playground.core.domain.sport.BaseballGameMetadata;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.domain.sport.FootballGameMetadata;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.domain.sport.PickleballGameMetadata;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.domain.sport.VolleyballGameMetadata;
import com.wilton.playground.core.exception.InsufficientGameRoleException;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameShareTokenRow;
import com.wilton.playground.core.security.ShareTokens;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import com.wilton.playground.core.service.GameCapabilityService;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.GameCapabilities;
import com.wilton.playground.core.service.dto.GameSearchResult;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import com.wilton.playground.core.service.dto.ViewerFollowingUsersResult;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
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
import java.util.function.Supplier;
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
    private final GameCapabilityService gameCapabilityService;
    private final FollowingActivityFeedService followingActivityFeedService;
    private final ConversionService conversionService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;
    private final GameRepository gameRepository;

    @Autowired
    public GameController(
            GameService gameService,
            GameLifecycleService gameLifecycleService,
            GameMetadataService gameMetadataService,
            GameCapabilityService gameCapabilityService,
            FollowingActivityFeedService followingActivityFeedService,
            ConversionService conversionService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            GameRepository gameRepository) {
        this.gameService = gameService;
        this.gameLifecycleService = gameLifecycleService;
        this.gameMetadataService = gameMetadataService;
        this.gameCapabilityService = gameCapabilityService;
        this.followingActivityFeedService = followingActivityFeedService;
        this.conversionService = conversionService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
        this.gameRepository = gameRepository;
    }

    @QueryMapping
    public GameGraphQLDto game(
            @Argument Long id, @Argument String token, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        if (principal == null) {
            principal = SecurityUtil.getAnonymousUser();
        }
        Game game = gameService.getGameStrict(id, principal, token);
        GameGraphQLDto dto = gameGraphQLDtoFactory.create(game);
        dto.setLinkAuthorized(ShareTokens.matches(game.getShareToken(), token));
        return dto;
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

        QueryGameRequest request = conversionService.convert(input, QueryGameRequest.class);
        boolean linkScoped = gameService.isLinkScoped(request, principal);
        Window<GameSearchResult> searchWindow =
                gameService.getGames(request, sort, subrange, principal, blockedUserContext);

        Set<Long> gameIds = searchWindow.stream().map(GameSearchResult::id).collect(Collectors.toUnmodifiableSet());
        Map<Long, Game> gameById = gameService
                .getGames(
                        gameIds,
                        Scrollable.ofSize(gameIds.size()),
                        principal,
                        blockedUserContext,
                        linkScoped ? gameIds : Set.of())
                .stream()
                .collect(Collectors.toMap(Game::getId, Function.identity()));

        Map<Long, GameGraphQLDto> dtoById = gameGraphQLDtoFactory.createMap(gameById.values());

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
            dto.setLinkAuthorized(linkScoped);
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
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
        } catch (InvalidInputException e) {
            if ("NULL_NOT_ALLOWED".equals(e.getCode())) {
                throw e;
            }
            return InvalidInputError.from(e);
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
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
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

    @BatchMapping(typeName = "Game", field = "viewerCan")
    public Map<GameGraphQLDto, GameViewerCanGraphQLDto> viewerCan(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        List<Long> gameIds = games.stream().map(GameGraphQLDto::getId).toList();
        Map<Long, GameCapabilities> capabilities = gameCapabilityService.capabilitiesFor(gameIds, principal);
        Map<GameGraphQLDto, GameViewerCanGraphQLDto> result = new HashMap<>();
        for (GameGraphQLDto game : games) {
            GameCapabilities gameCapabilities = capabilities.get(game.getId());
            if (gameCapabilities != null) {
                result.put(game, conversionService.convert(gameCapabilities, GameViewerCanGraphQLDto.class));
            }
        }
        return result;
    }

    @BatchMapping(typeName = "Game", field = "shareToken")
    public Map<GameGraphQLDto, String> shareToken(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        boolean signedIn = principal != null && !SecurityConstants.ANONYMOUS_USER_ID.equals(principal.id());
        List<GameGraphQLDto> publicLogged =
                games.stream().filter(GameController::isPublicLogged).toList();
        Set<Long> candidateIds = signedIn
                ? publicLogged.stream()
                        .filter(game -> !game.isLinkAuthorized())
                        .map(GameGraphQLDto::getId)
                        .collect(Collectors.toSet())
                : Set.of();
        Set<Long> memberIds = candidateIds.isEmpty()
                ? Set.of()
                : Set.copyOf(gameRepository.findMemberGameIds(candidateIds, principal.id()));
        List<GameGraphQLDto> eligible = publicLogged.stream()
                .filter(game -> game.isLinkAuthorized() || memberIds.contains(game.getId()))
                .toList();
        if (eligible.isEmpty()) {
            return Map.of();
        }

        Set<Long> eligibleIds = eligible.stream().map(GameGraphQLDto::getId).collect(Collectors.toSet());
        Map<Long, String> tokenById = gameRepository.findPublicShareTokenRowsByIdIn(eligibleIds).stream()
                .collect(Collectors.toMap(GameShareTokenRow::getId, GameShareTokenRow::getShareToken));
        Map<GameGraphQLDto, String> result = new HashMap<>();
        for (GameGraphQLDto game : eligible) {
            result.put(game, tokenById.get(game.getId()));
        }
        return result;
    }

    private static boolean isPublicLogged(GameGraphQLDto game) {
        return game.getOrigin() == GameOrigin.LOGGED && game.getVisibility() == GameVisibility.PUBLIC;
    }

    @BatchMapping(typeName = "Game", field = "viewerFollowingUsers")
    public Map<GameGraphQLDto, ViewerFollowingUsersGraphQLDto> viewerFollowingUsers(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        if (principal == null) {
            ViewerFollowingUsersGraphQLDto empty = new ViewerFollowingUsersGraphQLDto(List.of());
            return games.stream().collect(Collectors.toMap(Function.identity(), _ -> empty));
        }

        List<Long> gameIds = games.stream().map(GameGraphQLDto::getId).toList();

        Map<Long, ViewerFollowingUsersResult> followingUsersByGame =
                followingActivityFeedService.findViewerFollowingUsersForGames(gameIds, principal);

        ViewerFollowingUsersGraphQLDto empty = new ViewerFollowingUsersGraphQLDto(List.of());
        return games.stream().collect(Collectors.toMap(Function.identity(), game -> {
            ViewerFollowingUsersResult result = followingUsersByGame.get(game.getId());
            if (result == null) {
                return empty;
            }
            List<UserGraphQLDto> nodes = result.users().stream()
                    .map(u -> conversionService.convert(u, UserGraphQLDto.class))
                    .toList();
            return new ViewerFollowingUsersGraphQLDto(nodes);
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
        Instant startDate = Objects.requireNonNullElse(input.startDate(), Instant.now());
        return handleLifecycleTransition(() -> {
            Game game = gameLifecycleService.startGame(input.id(), startDate, principal);
            return new StartGameResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
        });
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object endGame(
            @Argument EndGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Instant endDate = Objects.requireNonNullElse(input.endDate(), Instant.now());
        return handleLifecycleTransition(() -> {
            Game game = gameLifecycleService.endGame(input.id(), endDate, principal);
            return new EndGameResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
        });
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object finalizeGameResults(
            @Argument FinalizeGameResultsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        return handleLifecycleTransition(() -> {
            Game game = gameLifecycleService.finalizeGameResults(input.id(), playgroundPrincipal);
            return new FinalizeGameResultsResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
        });
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object unfinalizeGameResults(
            @Argument UnfinalizeGameResultsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        return handleLifecycleTransition(() -> {
            Game game = gameLifecycleService.unfinalizeGameResults(input.id(), playgroundPrincipal);
            return new UnfinalizeGameResultsResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
        });
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object cancelGame(
            @Argument @Valid CancelGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Game game = gameLifecycleService.cancelGame(input.gameId(), input.reason(), principal);
            return new CancelGameResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
        } catch (GameNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), input.gameId());
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
        } catch (InsufficientGameRoleException e) {
            return new InsufficientGameRoleError(e.getMessage(), e.getGameId());
        } catch (InvalidGameStatusTransitionException e) {
            return new InvalidGameStatusTransitionError(e.getMessage(), e.getCurrentStatus());
        }
    }

    private Object handleLifecycleTransition(Supplier<Object> action) {
        try {
            return action.get();
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
        } catch (InvalidGameStatusTransitionException e) {
            return new InvalidGameStatusTransitionError(e.getMessage(), e.getCurrentStatus());
        }
    }
}
