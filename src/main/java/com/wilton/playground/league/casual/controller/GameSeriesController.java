package com.wilton.playground.league.casual.controller;

import static com.wilton.playground.common.util.ArgumentValueUtil.convertIfPresent;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.api.geo.dto.PlaceGraphQLDto;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.domain.geo.PlaceDetails;
import com.wilton.playground.common.repository.UniqueIndexes;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameMetadataResponseFactory;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.MapPlaces;
import com.wilton.playground.core.service.Venues;
import com.wilton.playground.league.casual.controller.dto.AddGameSeriesSkipDateResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.CreateGameSeriesInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.CreateGameSeriesResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.EndGameSeriesResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GameSeriesGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GameSeriesSkipDateInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.RemoveGameSeriesSkipDateResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.UpdateGameSeriesInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.UpdateGameSeriesResponseGraphQLDto;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.casual.service.dto.CreateGameSeriesRequest;
import com.wilton.playground.league.casual.service.dto.UpdateGameSeriesRequest;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.ArgumentValue;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class GameSeriesController {

    private static final String REQUEST_KEY = "game_series_request_key";

    private final GameSeriesService gameSeriesService;
    private final GroupService groupService;
    private final Venues venues;
    private final MapPlaces mapPlaces;
    private final ConversionService conversionService;
    private final GameMetadataResponseFactory gameMetadataResponseFactory;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @Autowired
    GameSeriesController(
            GameSeriesService gameSeriesService,
            GroupService groupService,
            Venues venues,
            MapPlaces mapPlaces,
            ConversionService conversionService,
            GameMetadataResponseFactory gameMetadataResponseFactory,
            GameGraphQLDtoFactory gameGraphQLDtoFactory) {
        this.gameSeriesService = gameSeriesService;
        this.groupService = groupService;
        this.venues = venues;
        this.mapPlaces = mapPlaces;
        this.conversionService = conversionService;
        this.gameMetadataResponseFactory = gameMetadataResponseFactory;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createGameSeries(
            @Argument @Valid CreateGameSeriesInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        CreateGameSeriesRequest request = conversionService.convert(input, CreateGameSeriesRequest.class);
        Place placeAtItsVenue = mapPlaces.placeOf(input.mapPlaceId(), request.place(), principal.id());
        GameSeries series;
        try {
            series = gameSeriesService.createGameSeries(request.withPlace(placeAtItsVenue), principal);
        } catch (DataIntegrityViolationException e) {
            if (!UniqueIndexes.isViolated(REQUEST_KEY, e)) {
                throw e;
            }
            series = gameSeriesService.findCreatedGameSeries(request, principal).orElseThrow(() -> e);
        }
        return new CreateGameSeriesResponseGraphQLDto(toDto(series));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateGameSeries(
            @Argument @Valid UpdateGameSeriesInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        UpdateGameSeriesRequest request = conversionService.convert(input, UpdateGameSeriesRequest.class);
        ArgumentValue<Place> placeAtItsVenue = convertIfPresent(
                request.place(),
                place -> mapPlaces.placeOf(input.place().value().mapPlaceId(), place, principal.id()));
        GameSeries series = gameSeriesService.updateGameSeries(request.withPlace(placeAtItsVenue), principal);
        return new UpdateGameSeriesResponseGraphQLDto(toDto(series));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object endGameSeries(
            @Argument Long seriesId,
            @Argument LocalDate lastDay,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        GameSeries series = gameSeriesService.endGameSeries(seriesId, lastDay, principal);
        return new EndGameSeriesResponseGraphQLDto(toDto(series));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addGameSeriesSkipDate(
            @Argument GameSeriesSkipDateInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        GameSeries series = gameSeriesService.addGameSeriesSkipDate(input.seriesId(), input.date(), principal);
        return new AddGameSeriesSkipDateResponseGraphQLDto(toDto(series));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeGameSeriesSkipDate(
            @Argument GameSeriesSkipDateInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        GameSeries series = gameSeriesService.removeGameSeriesSkipDate(input.seriesId(), input.date(), principal);
        return new RemoveGameSeriesSkipDateResponseGraphQLDto(toDto(series));
    }

    @SchemaMapping(typeName = "Group", field = "gameSeries")
    public Window<GameSeriesGraphQLDto> groupGameSeries(
            GroupGraphQLDto source,
            @Argument boolean onlyRunning,
            ScrollSubrange subrange,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        Scrollable scrollable = new Scrollable(
                GraphQLScrollUtil.defaultKeysetPosition(subrange),
                GraphQLScrollUtil.defaultLimit(subrange),
                GraphQLScrollUtil.NEWEST_FIRST);
        return gameSeriesService
                .findForGroup(source.getId(), onlyRunning, scrollable, principal)
                .map(this::toDto);
    }

    @SchemaMapping(typeName = "Group", field = "series")
    public GameSeriesGraphQLDto groupSeries(GroupGraphQLDto source, @Argument Long id) {
        return gameSeriesService
                .findInGroup(id, source.getId())
                .map(this::toDto)
                .orElse(null);
    }

    @SchemaMapping(typeName = "GameSeries", field = "gameDefaults")
    public Object gameDefaults(GameSeriesGraphQLDto source) {
        return gameMetadataResponseFactory.create(source.getGameDefaults());
    }

    @BatchMapping(typeName = "GameSeries", field = "group")
    public Map<GameSeriesGraphQLDto, GroupGraphQLDto> seriesGroup(List<GameSeriesGraphQLDto> sources) {
        Set<Long> groupIds =
                sources.stream().map(GameSeriesGraphQLDto::getGroupId).collect(Collectors.toSet());
        Map<Long, GroupGraphQLDto> groupsById = new HashMap<>();
        for (Group group : groupService.findAllByIds(groupIds)) {
            groupsById.put(group.getId(), conversionService.convert(group, GroupGraphQLDto.class));
        }
        Map<GameSeriesGraphQLDto, GroupGraphQLDto> result = new HashMap<>();
        for (GameSeriesGraphQLDto series : sources) {
            result.put(series, groupsById.get(series.getGroupId()));
        }
        return result;
    }

    @BatchMapping(typeName = "GameSeries", field = "timeZone")
    public Map<GameSeriesGraphQLDto, String> seriesTimeZone(List<GameSeriesGraphQLDto> sources) {
        Map<GameSeriesGraphQLDto, GroupGraphQLDto> groupsOfThoseWithoutTheirOwn = seriesGroup(sources.stream()
                .filter(series -> series.getPlaceTimeZone() == null)
                .toList());
        Map<GameSeriesGraphQLDto, String> result = new HashMap<>();
        for (GameSeriesGraphQLDto series : sources) {
            GroupGraphQLDto group = groupsOfThoseWithoutTheirOwn.get(series);
            result.put(series, group == null ? series.getPlaceTimeZone() : group.getTimezone());
        }
        return result;
    }

    @BatchMapping(typeName = "GameSeries", field = "place")
    public Map<GameSeriesGraphQLDto, PlaceGraphQLDto> seriesPlace(List<GameSeriesGraphQLDto> sources) {
        Map<Place, PlaceDetails> details = venues.detailsOf(
                sources.stream().map(GameSeriesGraphQLDto::getPlace).toList());
        Map<GameSeriesGraphQLDto, PlaceGraphQLDto> result = new HashMap<>();
        for (GameSeriesGraphQLDto series : sources) {
            result.put(series, conversionService.convert(details.get(series.getPlace()), PlaceGraphQLDto.class));
        }
        return result;
    }

    @BatchMapping(typeName = "GameSeries", field = "comingGames")
    public Map<GameSeriesGraphQLDto, List<GameGraphQLDto>> comingGames(List<GameSeriesGraphQLDto> sources) {
        Map<Long, List<Game>> gamesBySeriesId = gameSeriesService.findComingGames(
                sources.stream().map(GameSeriesGraphQLDto::getId).collect(Collectors.toSet()));
        Map<Long, GameGraphQLDto> dtosById = gameGraphQLDtoFactory.createMap(
                gamesBySeriesId.values().stream().flatMap(List::stream).toList());
        Map<GameSeriesGraphQLDto, List<GameGraphQLDto>> result = new HashMap<>();
        for (GameSeriesGraphQLDto series : sources) {
            result.put(
                    series,
                    gamesBySeriesId.getOrDefault(series.getId(), List.of()).stream()
                            .map(game -> dtosById.get(game.getId()))
                            .toList());
        }
        return result;
    }

    private GameSeriesGraphQLDto toDto(GameSeries series) {
        return conversionService.convert(series, GameSeriesGraphQLDto.class);
    }
}
