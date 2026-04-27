package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.controller.dto.error.GameNotFoundError;
import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;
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
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.LeagueTeamNotFoundException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.shared.controller.dto.error.BatchCapExceededError;
import java.util.ArrayList;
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
    public Object createScheduledGame(
            @Argument CreateScheduledGameInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Game game = scheduleService.createScheduledGame(
                    conversionService.convert(input, CreateScheduledGameRequest.class), principal);
            return new CreateScheduledGameResponseGraphQLDto(toGameDto(game));
        } catch (Exception e) {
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
            List<CreateScheduledGameRequest> requests = new ArrayList<>(rows.size());
            for (CreateScheduledGameInputGraphQLDto row : rows) {
                requests.add(conversionService.convert(row, CreateScheduledGameRequest.class));
            }
            CreateScheduledGamesServiceResult serviceResult = scheduleService.createScheduledGames(requests, principal);

            List<CreateScheduledGameRowResultGraphQLDto> rowResults =
                    new ArrayList<>(serviceResult.results().size());
            for (CreateScheduledGamesServiceResult.Item item : serviceResult.results()) {
                CreateScheduledGameInputGraphQLDto rowInput = rows.get(item.rowIndex());
                Object rowVariant;
                if (item.error() != null) {
                    rowVariant = mapCreateScheduledGameError(item.error(), rowInput.leagueId(), rowInput.seasonId());
                } else {
                    rowVariant = new CreateScheduledGameResponseGraphQLDto(toGameDto(item.game()));
                }
                rowResults.add(new CreateScheduledGameRowResultGraphQLDto(item.rowIndex(), rowVariant));
            }
            return new CreateScheduledGamesBatchResponseGraphQLDto(rowResults);
        } catch (BatchCapExceededException e) {
            return new BatchCapExceededError(e.getMessage(), e.getSubmittedCount(), e.getMaxCount());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object rescheduleGame(
            @Argument RescheduleGameInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Game game = scheduleService.rescheduleGame(input.gameId(), input.newStartDate(), principal);
            return new RescheduleGameResponseGraphQLDto(toGameDto(game));
        } catch (IllegalArgumentException e) {
            return new GameNotFoundError(e.getMessage(), input.gameId());
        } catch (InvalidGameStatusTransitionException | IllegalStateException e) {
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
        } catch (IllegalArgumentException e) {
            return new GameNotFoundError(e.getMessage(), input.gameId());
        } catch (InvalidGameStatusTransitionException e) {
            return new InvalidGameStatusTransitionError(e.getMessage(), e.getCurrentStatus());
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
        } catch (IllegalArgumentException e) {
            // The service throws IAE for "game not found", "ti not on game", "winner ti missing" —
            // most callers care about the gameId, so surface as GameNotFoundError. The TI-not-found
            // case is a probe-style edge that controller tests cover separately.
            return new GameNotFoundError(e.getMessage(), input.gameId());
        } catch (IllegalStateException e) {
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
        } catch (IllegalArgumentException e) {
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
     * single-row mutation. Unknown exceptions rethrow so the GraphQL error array carries them
     * (rather than coercing into an arbitrary error variant).
     */
    private Object mapCreateScheduledGameError(Exception e, Long leagueId, Long seasonId) {
        return switch (e) {
            case LeagueNotFoundException ex -> new LeagueNotFoundError(ex.getMessage(), leagueId);
            case LeagueArchivedException ex -> new LeagueArchivedError(ex.getMessage(), leagueId);
            case SeasonNotFoundException ex -> new SeasonNotFoundError(ex.getMessage(), seasonId);
            case LeagueTeamNotFoundException ex -> new LeagueTeamNotFoundError(ex.getMessage(), ex.getTeamId());
            case ArchivedLeagueTeamException ex -> new ArchivedLeagueTeamError(ex.getMessage(), ex.getTeamId());
            case InsufficientLeagueRoleException ex ->
                new InsufficientLeagueRoleError(ex.getMessage(), ex.getLeagueId());
            default -> {
                log.error("Unexpected error scheduling game", e);
                throw new RuntimeException("Unexpected error scheduling game", e);
            }
        };
    }
}
