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
import com.wilton.playground.league.exception.ArchivedLeagueTeamException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.LeagueTeamNotFoundException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LeagueScheduleController {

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
        } catch (LeagueNotFoundException e) {
            return new LeagueNotFoundError(e.getMessage(), input.leagueId());
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), input.leagueId());
        } catch (SeasonNotFoundException e) {
            return new SeasonNotFoundError(e.getMessage(), input.seasonId());
        } catch (LeagueTeamNotFoundException e) {
            return new LeagueTeamNotFoundError(e.getMessage(), e.getTeamId());
        } catch (ArchivedLeagueTeamException e) {
            return new ArchivedLeagueTeamError(e.getMessage(), e.getTeamId());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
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
}
