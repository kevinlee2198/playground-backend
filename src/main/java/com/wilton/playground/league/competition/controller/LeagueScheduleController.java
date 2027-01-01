package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.controller.dto.error.RefusedError;
import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.RefusedException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.reference.RequestReference;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.MapPlaces;
import com.wilton.playground.league.competition.controller.dto.CancelGamesInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CancelGamesResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateScheduledGameInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateScheduledGameResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.MoveGamesInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.MoveGamesResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.PublishScheduleInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.PublishScheduleResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.SeasonGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.TakeBackScheduleResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.error.ArchivedLeagueTeamError;
import com.wilton.playground.league.competition.controller.dto.error.InsufficientLeagueRoleError;
import com.wilton.playground.league.competition.controller.dto.error.InvalidScheduleInputError;
import com.wilton.playground.league.competition.controller.dto.error.LeagueArchivedError;
import com.wilton.playground.league.competition.controller.dto.error.LeagueTeamNotFoundError;
import com.wilton.playground.league.competition.controller.dto.error.SeasonNotFoundError;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.service.LeagueScheduleService;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import com.wilton.playground.league.competition.service.dto.PublishScheduleRequest;
import com.wilton.playground.league.exception.ArchivedLeagueTeamException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.InvalidScheduleInputException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueTeamNotFoundException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import jakarta.validation.Valid;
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
class LeagueScheduleController {

    private static final Logger log = LoggerFactory.getLogger(LeagueScheduleController.class);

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
            return new CreateScheduledGameResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
        } catch (LeagueArchivedException
                | SeasonNotFoundException
                | LeagueTeamNotFoundException
                | ArchivedLeagueTeamException
                | InsufficientLeagueRoleException
                | InvalidScheduleInputException
                | InputNotAcceptedException
                | ResourceNotFoundException e) {
            return mapCreateScheduledGameError(e, input.seasonId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object publishSchedule(
            @Argument @Valid PublishScheduleInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        PublishScheduleRequest request = input.toRequest();
        Season season = scheduleService.publishSchedule(
                request.withPlace(mapPlaces.placeOf(input.mapPlaceId(), request.place(), principal.id())), principal);
        return new PublishScheduleResponseGraphQLDto(toSeasonDto(season));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object takeBackSchedule(
            @Argument Long seasonId,
            @Argument Long divisionId,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new TakeBackScheduleResponseGraphQLDto(
                toSeasonDto(scheduleService.takeBackSchedule(seasonId, divisionId, principal)));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object cancelGames(
            @Argument @Valid CancelGamesInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new CancelGamesResponseGraphQLDto(
                toSeasonDto(scheduleService.cancelGames(input.gameIds(), input.reason(), principal)));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object moveGames(
            @Argument MoveGamesInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new MoveGamesResponseGraphQLDto(
                toSeasonDto(scheduleService.moveGames(input.gameIds(), input.toDate(), principal)));
    }

    private SeasonGraphQLDto toSeasonDto(Season season) {
        return conversionService.convert(season, SeasonGraphQLDto.class);
    }

    private static RefusedError refused(String what, RefusedException e) {
        String reference = RequestReference.current();
        log.info("Refused {}: {}, reference {}", what, e.getMessage(), reference);
        return new RefusedError(reference);
    }

    private static Object mapCreateScheduledGameError(Exception e, Long seasonId) {
        return switch (e) {
            case LeagueArchivedException ex -> new LeagueArchivedError(ex.getMessage(), ex.getLeagueId());
            case SeasonNotFoundException ex -> new SeasonNotFoundError(ex.getMessage(), seasonId);
            case LeagueTeamNotFoundException ex -> new LeagueTeamNotFoundError(ex.getMessage(), ex.getTeamId());
            case ArchivedLeagueTeamException ex -> new ArchivedLeagueTeamError(ex.getMessage(), ex.getTeamId());
            case InsufficientLeagueRoleException ex ->
                new InsufficientLeagueRoleError(ex.getMessage(), ex.getLeagueId());
            case ResourceNotFoundException ex -> refused("a scheduled game", ex);
            default -> new InvalidScheduleInputError(e.getMessage());
        };
    }
}
