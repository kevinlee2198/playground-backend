package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.controller.dto.error.GameNotFoundError;
import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;
import com.wilton.playground.common.exception.TeamInstanceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.controller.dto.error.InvalidGameStatusTransitionError;
import com.wilton.playground.core.controller.dto.error.TeamInstanceNotFoundError;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.league.competition.controller.dto.CancelGameInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CancelGameResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateScheduledGameInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateScheduledGameResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateScheduledGameResult;
import com.wilton.playground.league.competition.controller.dto.CreateScheduledGameRowResultGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateScheduledGamesBatchInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateScheduledGamesBatchResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.ForfeitGameInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.ForfeitGameResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.RefreshTeamInstanceInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.RefreshTeamInstanceResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.RescheduleGameInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.RescheduleGameResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.error.ArchivedLeagueTeamError;
import com.wilton.playground.league.competition.controller.dto.error.InsufficientLeagueRoleError;
import com.wilton.playground.league.competition.controller.dto.error.InvalidScheduleInputError;
import com.wilton.playground.league.competition.controller.dto.error.LeagueArchivedError;
import com.wilton.playground.league.competition.controller.dto.error.LeagueNotFoundError;
import com.wilton.playground.league.competition.controller.dto.error.LeagueSportNotSchedulableError;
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
import com.wilton.playground.league.exception.LeagueSportNotSchedulableException;
import com.wilton.playground.league.exception.LeagueTeamNotFoundException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.shared.controller.dto.error.BatchCapExceededError;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LeagueScheduleController {

    private static final Logger log = LoggerFactory.getLogger(LeagueScheduleController.class);

    private final LeagueScheduleService scheduleService;
    private final ConversionService conversionService;

    @Autowired
    public LeagueScheduleController(LeagueScheduleService scheduleService, ConversionService conversionService) {
        this.scheduleService = scheduleService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public CreateScheduledGameResult createScheduledGame(
            @Argument CreateScheduledGameInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Game game = scheduleService.createScheduledGame(
                    conversionService.convert(input, CreateScheduledGameRequest.class), principal);
            return new CreateScheduledGameResponseGraphQLDto(toGameDto(game));
        } catch (LeagueNotFoundException
                | LeagueArchivedException
                | SeasonNotFoundException
                | LeagueTeamNotFoundException
                | ArchivedLeagueTeamException
                | InsufficientLeagueRoleException
                | InvalidScheduleInputException
                | LeagueSportNotSchedulableException e) {
            return mapCreateScheduledGameError(e, input.leagueId(), input.seasonId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createScheduledGames(
            @Argument CreateScheduledGamesBatchInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        List<CreateScheduledGameInputGraphQLDto> rows = input.games();
        try {
            List<CreateScheduledGameRequest> requests = rows.stream()
                    .map(row -> conversionService.convert(row, CreateScheduledGameRequest.class))
                    .toList();
            CreateScheduledGamesServiceResult serviceResult = scheduleService.createScheduledGames(requests, principal);

            List<CreateScheduledGameRowResultGraphQLDto> rowResults = serviceResult.results().stream()
                    .map(item -> toRowResult(item, rows))
                    .toList();
            return new CreateScheduledGamesBatchResponseGraphQLDto(rowResults);
        } catch (BatchCapExceededException e) {
            return new BatchCapExceededError(e.getMessage(), e.getSubmittedCount(), e.getMaxCount());
        }
    }

    private CreateScheduledGameRowResultGraphQLDto toRowResult(
            CreateScheduledGamesServiceResult.Item item, List<CreateScheduledGameInputGraphQLDto> rows) {
        return switch (item) {
            case CreateScheduledGamesServiceResult.Item.Success success ->
                new CreateScheduledGameRowResultGraphQLDto(
                        success.rowIndex(), new CreateScheduledGameResponseGraphQLDto(toGameDto(success.game())));
            case CreateScheduledGamesServiceResult.Item.Failure failure -> {
                CreateScheduledGameInputGraphQLDto rowInput = rows.get(failure.rowIndex());
                yield new CreateScheduledGameRowResultGraphQLDto(
                        failure.rowIndex(),
                        mapCreateScheduledGameError(failure.error(), rowInput.leagueId(), rowInput.seasonId()));
            }
        };
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object rescheduleGame(
            @Argument RescheduleGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Game game = scheduleService.rescheduleGame(input.gameId(), input.newStartDate(), principal);
            return new RescheduleGameResponseGraphQLDto(toGameDto(game));
        } catch (GameNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), input.gameId());
        } catch (InvalidScheduleInputException | InvalidGameStatusTransitionException e) {
            return new InvalidGameStatusTransitionError(e.getMessage(), null);
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object cancelGame(
            @Argument CancelGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Game game = scheduleService.cancelGame(input.gameId(), principal);
            return new CancelGameResponseGraphQLDto(toGameDto(game));
        } catch (GameNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), input.gameId());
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
    public Object forfeitGame(
            @Argument ForfeitGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Game game = scheduleService.forfeitGame(input.gameId(), input.winnerTeamInstanceId(), principal);
            return new ForfeitGameResponseGraphQLDto(toGameDto(game));
        } catch (GameNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), input.gameId());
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
            TeamInstance teamInstance = scheduleService.refreshTeamInstanceFromTeam(input.teamInstanceId(), principal);
            return new RefreshTeamInstanceResponseGraphQLDto(toTeamInstanceDto(teamInstance));
        } catch (TeamInstanceNotFoundException e) {
            return new TeamInstanceNotFoundError(e.getMessage(), e.getTeamInstanceId());
        } catch (InvalidScheduleInputException e) {
            return new TeamInstanceNotFoundError(e.getMessage(), input.teamInstanceId());
        } catch (LeagueTeamNotFoundException e) {
            return new LeagueTeamNotFoundError(e.getMessage(), e.getTeamId());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        }
    }

    private GameGraphQLDto toGameDto(Game game) {
        return conversionService.convert(game, GameGraphQLDto.class);
    }

    private TeamInstanceGraphQLDto toTeamInstanceDto(TeamInstance teamInstance) {
        return conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class);
    }

    /**
     * Maps the same set of exceptions {@code createScheduledGame} raises into the
     * {@code CreateScheduledGameResult} union variants. Reused per-row by
     * {@code createScheduledGames} so each row gets the same typed error surface as the
     * single-row mutation. An unrecognised exception is logged and surfaced as
     * {@code InvalidScheduleInputError} so the per-row REQUIRES_NEW design is preserved (one bad
     * row never aborts siblings).
     */
    private CreateScheduledGameResult mapCreateScheduledGameError(Exception e, Long leagueId, Long seasonId) {
        return switch (e) {
            case LeagueNotFoundException ex -> new LeagueNotFoundError(ex.getMessage(), leagueId);
            case LeagueArchivedException ex -> new LeagueArchivedError(ex.getMessage(), leagueId);
            case SeasonNotFoundException ex -> new SeasonNotFoundError(ex.getMessage(), seasonId);
            case LeagueTeamNotFoundException ex -> new LeagueTeamNotFoundError(ex.getMessage(), ex.getTeamId());
            case ArchivedLeagueTeamException ex -> new ArchivedLeagueTeamError(ex.getMessage(), ex.getTeamId());
            case InsufficientLeagueRoleException ex ->
                new InsufficientLeagueRoleError(ex.getMessage(), ex.getLeagueId());
            case InvalidScheduleInputException ex -> new InvalidScheduleInputError(ex.getMessage());
            case LeagueSportNotSchedulableException ex ->
                new LeagueSportNotSchedulableError(
                        ex.getMessage(),
                        ex.getLeagueId(),
                        ex.getSportType(),
                        ex.getSupportedSports().stream().sorted().toList());
            default -> {
                log.error("Unexpected error scheduling game", e);
                yield new InvalidScheduleInputError(
                        e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            }
        };
    }
}
