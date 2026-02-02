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
import com.wilton.playground.core.controller.dto.sport.BasketballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.BasketballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.FootballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.FootballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.TennisGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.TennisParticipantMetadataGraphQLDto;
import com.wilton.playground.core.domain.BasketballGameMetadata;
import com.wilton.playground.core.domain.BasketballIndividualMetadata;
import com.wilton.playground.core.domain.BasketballTeamMetadata;
import com.wilton.playground.core.domain.FootballGameMetadata;
import com.wilton.playground.core.domain.FootballIndividualMetadata;
import com.wilton.playground.core.domain.FootballTeamMetadata;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMetadataEntity;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.IndividualParticipantMetadataEntity;
import com.wilton.playground.core.domain.Livestream;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.TeamParticipantMetadataEntity;
import com.wilton.playground.core.domain.TennisGameMetadata;
import com.wilton.playground.core.domain.TennisIndividualMetadata;
import com.wilton.playground.core.domain.TennisTeamMetadata;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.LivestreamService;
import com.wilton.playground.core.service.ParticipantMetadataService;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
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
    private final ParticipantMetadataService participantMetadataService;
    private final ConversionService conversionService;

    @Autowired
    public GameController(
            GameService gameService,
            GameParticipantService gameParticipantService,
            GameLifecycleService gameLifecycleService,
            LivestreamService livestreamService,
            GameMetadataService gameMetadataService,
            ParticipantMetadataService participantMetadataService,
            ConversionService conversionService) {
        this.gameService = gameService;
        this.gameParticipantService = gameParticipantService;
        this.gameLifecycleService = gameLifecycleService;
        this.livestreamService = livestreamService;
        this.gameMetadataService = gameMetadataService;
        this.participantMetadataService = participantMetadataService;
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
    public CreateGameResponseGraphQLDto createGame(
            @Argument CreateGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Game game = gameService.createGame(conversionService.convert(input, CreateGameRequest.class), principal);
        CreateGameResponseGraphQLDto response = new CreateGameResponseGraphQLDto();
        response.setGame(toGameGraphQLDto(game));
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public UpdateGameResponseGraphQLDto updateGame(
            @Argument UpdateGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Game game = gameService.updateGame(conversionService.convert(input, UpdateGameRequest.class), principal);
        UpdateGameResponseGraphQLDto response = new UpdateGameResponseGraphQLDto();
        response.setGame(toGameGraphQLDto(game));
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public DeleteGameResponseGraphQLDto deleteGame(
            @Argument DeleteGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        gameService.deleteGame(input.id(), principal);
        DeleteGameResponseGraphQLDto response = new DeleteGameResponseGraphQLDto();
        response.setId(input.id());
        return response;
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
                    gameParticipantService.getTeamInstancesByGameId(game.getId(), scrollable);
            return teamInstances.map(
                    teamInstance -> conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class));
        } else {
            Window<IndividualParticipant> individuals =
                    gameParticipantService.getIndividualParticipantsByGameId(game.getId(), scrollable);
            return individuals.map(i -> conversionService.convert(i, IndividualParticipantGraphQLDto.class));
        }
    }

    @BatchMapping(typeName = "Game", field = "metadata")
    public Map<GameGraphQLDto, Object> gameMetadata(List<GameGraphQLDto> games) {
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

    @BatchMapping(typeName = "TeamInstance", field = "metadata")
    public Map<TeamInstanceGraphQLDto, Object> teamInstanceMetadata(List<TeamInstanceGraphQLDto> teamInstances) {
        Map<TeamInstanceGraphQLDto, Object> result = new HashMap<>();
        teamInstances.stream()
                .collect(Collectors.groupingBy(TeamInstanceGraphQLDto::getSportType))
                .forEach((sportType, instancesForSport) -> {
                    List<Long> ids = instancesForSport.stream()
                            .map(TeamInstanceGraphQLDto::getId)
                            .toList();
                    Scrollable scrollable =
                            new Scrollable(ScrollPosition.offset(), Limit.of(ids.size()), Sort.by("id"));
                    Map<Long, TeamParticipantMetadataEntity> metadataById =
                            participantMetadataService.getTeamMetadata(ids, sportType, scrollable).getContent().stream()
                                    .collect(Collectors.toMap(
                                            TeamParticipantMetadataEntity::getId, Function.identity()));
                    for (TeamInstanceGraphQLDto ti : instancesForSport) {
                        TeamParticipantMetadataEntity metadata = metadataById.get(ti.getId());
                        result.put(ti, metadata != null ? convertTeamMetadata(metadata) : null);
                    }
                });
        return result;
    }

    @BatchMapping(typeName = "IndividualParticipant", field = "metadata")
    public Map<IndividualParticipantGraphQLDto, Object> individualParticipantMetadata(
            List<IndividualParticipantGraphQLDto> individualParticipants) {
        Map<IndividualParticipantGraphQLDto, Object> result = new HashMap<>();
        individualParticipants.stream()
                .collect(Collectors.groupingBy(IndividualParticipantGraphQLDto::getSportType))
                .forEach((sportType, participantsForSport) -> {
                    List<Long> ids = participantsForSport.stream()
                            .map(IndividualParticipantGraphQLDto::getId)
                            .toList();
                    Scrollable scrollable =
                            new Scrollable(ScrollPosition.offset(), Limit.of(ids.size()), Sort.by("id"));
                    Map<Long, IndividualParticipantMetadataEntity> metadataById =
                            participantMetadataService
                                    .getIndividualMetadata(ids, sportType, scrollable)
                                    .getContent()
                                    .stream()
                                    .collect(Collectors.toMap(
                                            IndividualParticipantMetadataEntity::getId, Function.identity()));
                    for (IndividualParticipantGraphQLDto ip : participantsForSport) {
                        IndividualParticipantMetadataEntity metadata = metadataById.get(ip.getId());
                        result.put(ip, metadata != null ? convertIndividualMetadata(metadata) : null);
                    }
                });
        return result;
    }

    private Object convertGameMetadata(GameMetadataEntity metadata) {
        return switch (metadata) {
            case BasketballGameMetadata m -> conversionService.convert(m, BasketballGameMetadataGraphQLDto.class);
            case TennisGameMetadata m -> conversionService.convert(m, TennisGameMetadataGraphQLDto.class);
            case FootballGameMetadata m -> conversionService.convert(m, FootballGameMetadataGraphQLDto.class);
        };
    }

    private Object convertTeamMetadata(TeamParticipantMetadataEntity metadata) {
        return switch (metadata) {
            case BasketballTeamMetadata m ->
                conversionService.convert(m, BasketballParticipantMetadataGraphQLDto.class);
            case TennisTeamMetadata m -> conversionService.convert(m, TennisParticipantMetadataGraphQLDto.class);
            case FootballTeamMetadata m -> conversionService.convert(m, FootballParticipantMetadataGraphQLDto.class);
        };
    }

    private Object convertIndividualMetadata(IndividualParticipantMetadataEntity metadata) {
        return switch (metadata) {
            case BasketballIndividualMetadata m ->
                conversionService.convert(m, BasketballParticipantMetadataGraphQLDto.class);
            case TennisIndividualMetadata m -> conversionService.convert(m, TennisParticipantMetadataGraphQLDto.class);
            case FootballIndividualMetadata m ->
                conversionService.convert(m, FootballParticipantMetadataGraphQLDto.class);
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
    public StartGameResponseGraphQLDto startGame(
            @Argument StartGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Instant startDate = Objects.requireNonNullElse(input.startDate(), Instant.now());
        Game game = gameLifecycleService.startGame(input.id(), startDate, principal);
        StartGameResponseGraphQLDto response = new StartGameResponseGraphQLDto();
        response.setGame(toGameGraphQLDto(game));
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public EndGameResponseGraphQLDto endGame(
            @Argument EndGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Instant endDate = Objects.requireNonNullElse(input.endDate(), Instant.now());
        Game game = gameLifecycleService.endGame(input.id(), endDate, principal);
        EndGameResponseGraphQLDto response = new EndGameResponseGraphQLDto();
        response.setGame(toGameGraphQLDto(game));
        return response;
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
