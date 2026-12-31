package com.wilton.playground.core.controller;

import static com.wilton.playground.common.util.ArgumentValueUtil.convertIfPresent;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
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
import com.wilton.playground.core.controller.dto.ResumeGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.ResumeGameResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.StartGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.StartGameResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.UnfinalizeGameResultsInputGraphQLDto;
import com.wilton.playground.core.controller.dto.UnfinalizeGameResultsResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdateGameResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.ViewerFollowingUsersGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.baseball.BaseballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.basketball.BasketballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.football.FootballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.pickleball.PickleballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.soccer.SoccerGameMetadataGraphQLDto;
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
import com.wilton.playground.core.domain.sport.SoccerGameMetadata;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.domain.sport.VolleyballGameMetadata;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameShareTokenRow;
import com.wilton.playground.core.security.ShareTokens;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.MapPlaces;
import com.wilton.playground.core.service.dto.CreateGameRequest;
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
class GameController {
    private final GameService gameService;
    private final GameLifecycleService gameLifecycleService;
    private final GameMetadataService gameMetadataService;
    private final FollowingActivityFeedService followingActivityFeedService;
    private final MapPlaces mapPlaces;
    private final ConversionService conversionService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;
    private final GameRepository gameRepository;

    @Autowired
    GameController(
            GameService gameService,
            GameLifecycleService gameLifecycleService,
            GameMetadataService gameMetadataService,
            FollowingActivityFeedService followingActivityFeedService,
            MapPlaces mapPlaces,
            ConversionService conversionService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            GameRepository gameRepository) {
        this.gameService = gameService;
        this.gameLifecycleService = gameLifecycleService;
        this.gameMetadataService = gameMetadataService;
        this.followingActivityFeedService = followingActivityFeedService;
        this.mapPlaces = mapPlaces;
        this.conversionService = conversionService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
        this.gameRepository = gameRepository;
    }

    @QueryMapping
    public GameGraphQLDto game(
            @Argument Long id, @Argument String token, @AuthenticationPrincipal PlaygroundPrincipal principal) {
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

        input = Objects.requireNonNullElse(input, GameFilterInputGraphQLDto.empty());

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
                .getGames(gameIds, Scrollable.ofSize(gameIds.size()), principal, linkScoped ? gameIds : Set.of())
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
            @Argument @Valid CreateGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        CreateGameRequest request = conversionService.convert(input, CreateGameRequest.class);
        request.setPlace(mapPlaces.placeOf(input.mapPlaceId(), request.getPlace(), principal.id()));
        Game game = gameService.createGame(request, principal);
        return new CreateGameResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateGame(
            @Argument @Valid UpdateGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        UpdateGameRequest request = conversionService.convert(input, UpdateGameRequest.class);
        request.setPlace(convertIfPresent(
                request.getPlace(),
                place -> mapPlaces.placeOf(input.place().value().mapPlaceId(), place, principal.id())));
        Game game = gameService.updateGame(request, principal);
        return new UpdateGameResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object deleteGame(
            @Argument DeleteGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new DeleteGameResponseGraphQLDto(gameService.deleteGame(input.id(), principal));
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

    @BatchMapping(typeName = "Game", field = "shareToken")
    public Map<GameGraphQLDto, String> shareToken(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        List<GameGraphQLDto> publicLogged =
                games.stream().filter(GameController::isPublicLogged).toList();
        Set<Long> candidateIds = principal != null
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
            case SoccerGameMetadata m -> conversionService.convert(m, SoccerGameMetadataGraphQLDto.class);
        };
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object startGame(
            @Argument StartGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Instant startedAt = Objects.requireNonNullElse(input.startedAt(), Instant.now());
        Game game = gameLifecycleService.startGame(input.id(), startedAt, principal);
        return new StartGameResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object endGame(
            @Argument EndGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Instant endedAt = Objects.requireNonNullElse(input.endedAt(), Instant.now());
        Game game = gameLifecycleService.endGame(input.id(), endedAt, principal);
        return new EndGameResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object finalizeGameResults(
            @Argument FinalizeGameResultsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        Game game = gameLifecycleService.finalizeGameResults(input.id(), playgroundPrincipal);
        return new FinalizeGameResultsResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object unfinalizeGameResults(
            @Argument UnfinalizeGameResultsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        Game game = gameLifecycleService.unfinalizeGameResults(input.id(), playgroundPrincipal);
        return new UnfinalizeGameResultsResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object cancelGame(
            @Argument @Valid CancelGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Game game = gameLifecycleService.cancelGame(input.gameId(), input.note(), principal);
        return new CancelGameResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object resumeGame(
            @Argument ResumeGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Game game = gameLifecycleService.resumeGame(input.gameId(), principal);
        return new ResumeGameResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
    }
}
