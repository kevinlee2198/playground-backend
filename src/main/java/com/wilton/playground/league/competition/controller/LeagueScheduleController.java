package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.MapPlaces;
import com.wilton.playground.core.service.dto.LogLeagueGameRequest;
import com.wilton.playground.league.competition.controller.dto.AddPlayedLeagueGameInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.AddPlayedLeagueGameResponseGraphQLDto;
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
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.service.LeagueScheduleService;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import com.wilton.playground.league.competition.service.dto.PublishScheduleRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class LeagueScheduleController {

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
        CreateScheduledGameRequest request = conversionService.convert(input, CreateScheduledGameRequest.class);
        Game game = scheduleService.createScheduledGame(
                request.withPlace(mapPlaces.placeOf(input.mapPlaceId(), request.place(), principal.id())), principal);
        return new CreateScheduledGameResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addPlayedLeagueGame(
            @Argument @Valid AddPlayedLeagueGameInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        LogLeagueGameRequest request = input.toRequest();
        Game game = scheduleService.addPlayedGame(
                request.withPlace(mapPlaces.placeOf(input.mapPlaceId(), request.place(), principal.id())), principal);
        return new AddPlayedLeagueGameResponseGraphQLDto(gameGraphQLDtoFactory.create(game));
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
}
