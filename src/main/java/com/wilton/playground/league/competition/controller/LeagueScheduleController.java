package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.controller.dto.error.GameNotFoundError;
import com.wilton.playground.common.controller.dto.error.RefusedError;
import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.TeamInstanceNotFoundException;
import com.wilton.playground.common.logging.FailureLog;
import com.wilton.playground.common.reference.RequestReference;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.controller.dto.error.InvalidGameStatusTransitionError;
import com.wilton.playground.core.controller.dto.error.TeamInstanceNotFoundError;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.service.MapPlaces;
import com.wilton.playground.league.competition.controller.dto.CreateScheduledGameInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateScheduledGameResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateScheduledGameRowOutcomeGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateScheduledGamesBatchInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateScheduledGamesBatchResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.ForfeitGameInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.ForfeitGameResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.RefreshTeamInstanceInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.RefreshTeamInstanceResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.error.ArchivedLeagueTeamError;
import com.wilton.playground.league.competition.controller.dto.error.InsufficientLeagueRoleError;
import com.wilton.playground.league.competition.controller.dto.error.InvalidScheduleInputError;
import com.wilton.playground.league.competition.controller.dto.error.LeagueArchivedError;
import com.wilton.playground.league.competition.controller.dto.error.LeagueNotFoundError;
import com.wilton.playground.league.competition.controller.dto.error.LeagueTeamNotFoundError;
import com.wilton.playground.league.competition.controller.dto.error.SeasonNotFoundError;
import com.wilton.playground.league.competition.service.LeagueScheduleService;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGamesServiceResult;
import com.wilton.playground.league.exception.ArchivedLeagueTeamException;
import com.wilton.playground.league.exception.BatchCapExceededException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.InvalidScheduleInputException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.LeagueTeamNotFoundException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.shared.controller.dto.error.BatchCapExceededError;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class LeagueScheduleController {

    private static final Logger log = LoggerFactory.getLogger(LeagueScheduleController.class);

    private static final String UNEXPECTED_ROW_FAILURE_MESSAGE = "This game could not be scheduled. Try again.";

    private final LeagueScheduleService scheduleService;
    private final MapPlaces mapPlaces;
    private final ConversionService conversionService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @Autowired
    LeagueScheduleController(
            LeagueScheduleService scheduleService,
            MapPlaces mapPlaces,
            ConversionService conversionService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory) {
        this.scheduleService = scheduleService;
        this.mapPlaces = mapPlaces;
        this.conversionService = conversionService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createScheduledGame(
            @Argument @Valid CreateScheduledGameInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            CreateScheduledGameRequest request = conversionService.convert(input, CreateScheduledGameRequest.class);
            Game game = scheduleService.createScheduledGame(
                    request.withPlace(mapPlaces.placeOf(input.mapPlaceId(), request.place(), principal.id())),
                    principal);
            return new CreateScheduledGameResponseGraphQLDto(toGameDto(game));
        } catch (LeagueNotFoundException
                | LeagueArchivedException
                | SeasonNotFoundException
                | LeagueTeamNotFoundException
                | ArchivedLeagueTeamException
                | InsufficientLeagueRoleException
                | InvalidScheduleInputException
                | ResourceNotFoundException e) {
            return mapCreateScheduledGameError(e, input.leagueId(), input.seasonId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createScheduledGames(
            @Argument @Valid CreateScheduledGamesBatchInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        List<CreateScheduledGameInputGraphQLDto> rows = input.games();
        try {
            CreateScheduledGamesServiceResult serviceResult =
                    scheduleService.createScheduledGames(toRequests(rows, principal), principal);

            List<CreateScheduledGameRowOutcomeGraphQLDto> rowOutcomes = serviceResult.results().stream()
                    .map(item -> toRowOutcome(item, rows))
                    .toList();
            return new CreateScheduledGamesBatchResponseGraphQLDto(rowOutcomes);
        } catch (BatchCapExceededException e) {
            return new BatchCapExceededError(e.getMessage(), e.getSubmittedCount(), e.getMaxCount());
        }
    }

    private List<CreateScheduledGameRequest> toRequests(
            List<CreateScheduledGameInputGraphQLDto> rows, PlaygroundPrincipal principal) {
        boolean tooMany = rows.size() > LeagueScheduleService.MAX_SCHEDULED_GAMES_BATCH;
        List<String> mapPlaceIds = tooMany
                ? List.of()
                : rows.stream()
                        .map(CreateScheduledGameInputGraphQLDto::mapPlaceId)
                        .filter(Objects::nonNull)
                        .toList();
        Map<String, Long> venueIds = mapPlaces.venuesOf(mapPlaceIds, principal.id());
        return rows.stream()
                .map(row -> {
                    CreateScheduledGameRequest request =
                            conversionService.convert(row, CreateScheduledGameRequest.class);
                    return request.withPlace(Place.movedToVenue(request.place(), venueIds.get(row.mapPlaceId())));
                })
                .toList();
    }

    private CreateScheduledGameRowOutcomeGraphQLDto toRowOutcome(
            CreateScheduledGamesServiceResult.Item item, List<CreateScheduledGameInputGraphQLDto> rows) {
        return switch (item) {
            case CreateScheduledGamesServiceResult.Item.Success success ->
                new CreateScheduledGameRowOutcomeGraphQLDto(
                        success.rowIndex(), new CreateScheduledGameResponseGraphQLDto(toGameDto(success.game())));
            case CreateScheduledGamesServiceResult.Item.Failure failure -> {
                CreateScheduledGameInputGraphQLDto rowInput = rows.get(failure.rowIndex());
                yield new CreateScheduledGameRowOutcomeGraphQLDto(
                        failure.rowIndex(),
                        mapCreateScheduledGameError(failure.error(), rowInput.leagueId(), rowInput.seasonId()));
            }
        };
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object forfeitGame(
            @Argument ForfeitGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Game game = scheduleService.forfeitGame(input.gameId(), input.winnerTeamInstanceId(), principal);
            return new ForfeitGameResponseGraphQLDto(toGameDto(game));
        } catch (GameNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), input.gameId());
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), e.getLeagueId());
        } catch (TeamInstanceNotFoundException e) {
            return new TeamInstanceNotFoundError(e.getMessage(), e.getTeamInstanceId());
        } catch (InvalidGameStatusTransitionException e) {
            return new InvalidGameStatusTransitionError(e.getMessage(), e.getCurrentStatus());
        } catch (InvalidScheduleInputException e) {
            return new InvalidGameStatusTransitionError(e.getMessage(), null);
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object refreshTeamInstanceFromTeam(
            @Argument RefreshTeamInstanceInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameSide side = scheduleService.refreshTeamInstanceFromTeam(input.teamInstanceId(), principal);
            return new RefreshTeamInstanceResponseGraphQLDto(toTeamInstanceDto(side));
        } catch (TeamInstanceNotFoundException e) {
            return new TeamInstanceNotFoundError(e.getMessage(), e.getTeamInstanceId());
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), e.getLeagueId());
        } catch (LeagueTeamNotFoundException e) {
            return new LeagueTeamNotFoundError(e.getMessage(), e.getTeamId());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        }
    }

    private GameGraphQLDto toGameDto(Game game) {
        return gameGraphQLDtoFactory.create(game);
    }

    private TeamInstanceGraphQLDto toTeamInstanceDto(GameSide side) {
        TeamInstanceGraphQLDto dto = conversionService.convert(side, TeamInstanceGraphQLDto.class);
        dto.setSportType(side.getGame().getSportType());
        return dto;
    }

    private Object mapCreateScheduledGameError(Exception e, Long leagueId, Long seasonId) {
        return switch (e) {
            case LeagueNotFoundException ex -> new LeagueNotFoundError(ex.getMessage(), leagueId);
            case LeagueArchivedException ex -> new LeagueArchivedError(ex.getMessage(), leagueId);
            case SeasonNotFoundException ex -> new SeasonNotFoundError(ex.getMessage(), seasonId);
            case LeagueTeamNotFoundException ex -> new LeagueTeamNotFoundError(ex.getMessage(), ex.getTeamId());
            case ArchivedLeagueTeamException ex -> new ArchivedLeagueTeamError(ex.getMessage(), ex.getTeamId());
            case InsufficientLeagueRoleException ex ->
                new InsufficientLeagueRoleError(ex.getMessage(), ex.getLeagueId());
            case InvalidScheduleInputException ex -> new InvalidScheduleInputError(ex.getMessage());
            case ResourceNotFoundException ex -> {
                String reference = RequestReference.current();
                log.info("Refused a scheduled game: {}, reference {}", ex.getMessage(), reference);
                yield new RefusedError(reference);
            }
            default -> {
                FailureLog.write(log, Level.ERROR, "Mutation.createScheduledGames", RequestReference.current(), e);
                yield new InvalidScheduleInputError(UNEXPECTED_ROW_FAILURE_MESSAGE);
            }
        };
    }
}
