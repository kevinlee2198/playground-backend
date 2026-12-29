package com.wilton.playground.league.casual.controller;

import static com.wilton.playground.common.util.ArgumentValueUtil.convertIfPresent;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.api.geo.dto.PlaceGraphQLDto;
import com.wilton.playground.common.controller.dto.error.RefusedError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.domain.geo.PlaceDetails;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.reference.RequestReference;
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
import com.wilton.playground.league.casual.controller.dto.GameSeriesOccurrenceGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GameSeriesSkipDateInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.RemoveGameSeriesSkipDateResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.UpdateGameSeriesInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.UpdateGameSeriesResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.WeeklyRecurrenceGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.error.GameSeriesEndedError;
import com.wilton.playground.league.casual.controller.dto.error.GameSeriesNotFoundError;
import com.wilton.playground.league.casual.controller.dto.error.GroupArchivedError;
import com.wilton.playground.league.casual.controller.dto.error.GroupNotFoundError;
import com.wilton.playground.league.casual.controller.dto.error.InsufficientGroupRoleError;
import com.wilton.playground.league.casual.controller.dto.error.OccurrenceAlreadyMaterializedError;
import com.wilton.playground.league.casual.controller.dto.error.RecurrenceInvalidError;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.rrule.RecurrenceField;
import com.wilton.playground.league.casual.rrule.RruleValidator;
import com.wilton.playground.league.casual.rrule.WeeklyRecurrence;
import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.casual.service.dto.CreateGameSeriesRequest;
import com.wilton.playground.league.casual.service.dto.GameSeriesOccurrence;
import com.wilton.playground.league.casual.service.dto.UpdateGameSeriesRequest;
import com.wilton.playground.league.competition.controller.dto.error.StaleWriteError;
import com.wilton.playground.league.exception.GameSeriesEndedException;
import com.wilton.playground.league.exception.GameSeriesNotFoundException;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.exception.OccurrenceAlreadyMaterializedException;
import com.wilton.playground.league.exception.RecurrenceInvalidException;
import com.wilton.playground.league.exception.StaleWriteException;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Sort;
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

    private static final Logger log = LoggerFactory.getLogger(GameSeriesController.class);

    private final GameSeriesService gameSeriesService;
    private final GroupService groupService;
    private final Venues venues;
    private final MapPlaces mapPlaces;
    private final ConversionService conversionService;
    private final GameMetadataResponseFactory gameMetadataResponseFactory;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;
    private final RruleValidator rruleValidator;

    @Autowired
    GameSeriesController(
            GameSeriesService gameSeriesService,
            GroupService groupService,
            Venues venues,
            MapPlaces mapPlaces,
            ConversionService conversionService,
            GameMetadataResponseFactory gameMetadataResponseFactory,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            RruleValidator rruleValidator) {
        this.gameSeriesService = gameSeriesService;
        this.groupService = groupService;
        this.venues = venues;
        this.mapPlaces = mapPlaces;
        this.conversionService = conversionService;
        this.gameMetadataResponseFactory = gameMetadataResponseFactory;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
        this.rruleValidator = rruleValidator;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createGameSeries(
            @Argument @Valid CreateGameSeriesInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            CreateGameSeriesRequest request = conversionService.convert(input, CreateGameSeriesRequest.class);
            GameSeries series = gameSeriesService.createGameSeries(
                    request.withPlace(mapPlaces.placeOf(input.mapPlaceId(), request.place(), principal.id())),
                    principal);
            return new CreateGameSeriesResponseGraphQLDto(toDto(series));
        } catch (GroupNotFoundException e) {
            return new GroupNotFoundError(e.getMessage(), input.groupId());
        } catch (InsufficientGroupRoleException e) {
            return new InsufficientGroupRoleError(e.getMessage(), e.getGroupId());
        } catch (GroupArchivedException e) {
            return new GroupArchivedError(e.getMessage(), e.getGroupId());
        } catch (RecurrenceInvalidException e) {
            return recurrenceInvalidError(e);
        } catch (ResourceNotFoundException e) {
            return refusedError("createGameSeries", e);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateGameSeries(
            @Argument @Valid UpdateGameSeriesInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            UpdateGameSeriesRequest request = conversionService.convert(input, UpdateGameSeriesRequest.class);
            ArgumentValue<Place> placeAtItsVenue = convertIfPresent(
                    request.place(),
                    place -> mapPlaces.placeOf(input.place().value().mapPlaceId(), place, principal.id()));
            GameSeries series = gameSeriesService.updateGameSeries(request.withPlace(placeAtItsVenue), principal);
            return new UpdateGameSeriesResponseGraphQLDto(toDto(series));
        } catch (GameSeriesNotFoundException e) {
            return new GameSeriesNotFoundError(e.getMessage(), e.getSeriesId());
        } catch (InsufficientGroupRoleException e) {
            return new InsufficientGroupRoleError(e.getMessage(), e.getGroupId());
        } catch (GroupArchivedException e) {
            return new GroupArchivedError(e.getMessage(), e.getGroupId());
        } catch (GameSeriesEndedException e) {
            return new GameSeriesEndedError(e.getMessage(), e.getSeriesId());
        } catch (RecurrenceInvalidException e) {
            return recurrenceInvalidError(e);
        } catch (InvalidRequestException | WrongStateException | ResourceNotFoundException e) {
            return refusedError("updateGameSeries", e);
        } catch (StaleWriteException e) {
            return new StaleWriteError(e.getMessage(), "GameSeries", input.seriesId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object endGameSeries(@Argument Long seriesId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            return new EndGameSeriesResponseGraphQLDto(toDto(gameSeriesService.endGameSeries(seriesId, principal)));
        } catch (GameSeriesNotFoundException e) {
            return new GameSeriesNotFoundError(e.getMessage(), e.getSeriesId());
        } catch (InsufficientGroupRoleException e) {
            return new InsufficientGroupRoleError(e.getMessage(), e.getGroupId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addGameSeriesSkipDate(
            @Argument GameSeriesSkipDateInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameSeries series = gameSeriesService.addGameSeriesSkipDate(input.seriesId(), input.date(), principal);
            return new AddGameSeriesSkipDateResponseGraphQLDto(toDto(series));
        } catch (RuntimeException e) {
            return mapSkipDateError(e);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeGameSeriesSkipDate(
            @Argument GameSeriesSkipDateInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameSeries series = gameSeriesService.removeGameSeriesSkipDate(input.seriesId(), input.date(), principal);
            return new RemoveGameSeriesSkipDateResponseGraphQLDto(toDto(series));
        } catch (RuntimeException e) {
            return mapSkipDateError(e);
        }
    }

    @SchemaMapping(typeName = "Group", field = "gameSeries")
    public Window<GameSeriesGraphQLDto> groupGameSeries(
            GroupGraphQLDto source,
            @Argument GameSeriesStatus status,
            ScrollSubrange subrange,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        Scrollable scrollable = new Scrollable(
                GraphQLScrollUtil.defaultKeysetPosition(subrange),
                GraphQLScrollUtil.defaultLimit(subrange),
                Sort.by("id").descending());
        return gameSeriesService
                .findForGroup(source.getId(), status, scrollable, principal)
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

    @SchemaMapping(typeName = "GameSeries", field = "recurrence")
    public WeeklyRecurrenceGraphQLDto recurrence(GameSeriesGraphQLDto source) {
        WeeklyRecurrence recurrence = rruleValidator.parse(source.getRrule());
        return new WeeklyRecurrenceGraphQLDto(
                recurrence.intervalWeeks(),
                recurrence.effectiveDays(source.getDtstart().toLocalDate()).stream()
                        .sorted()
                        .toList(),
                recurrence.untilDate(),
                recurrence.count());
    }

    @SchemaMapping(typeName = "GameSeries", field = "upcomingOccurrences")
    public List<GameSeriesOccurrenceGraphQLDto> upcomingOccurrences(
            GameSeriesGraphQLDto source,
            @Argument LocalDate from,
            @Argument LocalDate to,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        List<GameSeriesOccurrence> occurrences =
                gameSeriesService.upcomingOccurrences(source.getId(), from, to, principal);
        Map<Long, GameGraphQLDto> gamesById = gameGraphQLDtoFactory.createMap(occurrences.stream()
                .map(GameSeriesOccurrence::materializedGame)
                .filter(Objects::nonNull)
                .toList());
        return occurrences.stream()
                .map(occurrence -> {
                    Game game = occurrence.materializedGame();
                    return new GameSeriesOccurrenceGraphQLDto(
                            source,
                            occurrence.localOccurrenceDate(),
                            occurrence.startInstant(),
                            occurrence.skipped(),
                            game == null ? null : gamesById.get(game.getId()));
                })
                .toList();
    }

    private GameSeriesGraphQLDto toDto(GameSeries series) {
        return conversionService.convert(series, GameSeriesGraphQLDto.class);
    }

    private static RefusedError refusedError(String mutation, RuntimeException e) {
        String reference = RequestReference.current();
        log.info("Refused Mutation.{}: {}, reference {}", mutation, e.getMessage(), reference);
        return new RefusedError(reference);
    }

    private static RecurrenceInvalidError recurrenceInvalidError(RecurrenceInvalidException e) {
        String message =
                switch (e.getCode()) {
                    case RecurrenceInvalidException.REQUIRED -> "A recurrence is required.";
                    case RecurrenceInvalidException.OUT_OF_RANGE ->
                        e.getField() == RecurrenceField.COUNT
                                ? "Occurrence count must be between 1 and 260."
                                : "Repeat every 1 or 2 weeks.";
                    case RecurrenceInvalidException.TOO_FAR ->
                        e.getField() == RecurrenceField.DTSTART
                                ? "This start date puts the end date more than 5 years out."
                                : "The end date must be within 5 years of the first game.";
                    case RecurrenceInvalidException.BEFORE_DTSTART ->
                        e.getField() == RecurrenceField.DTSTART
                                ? "This start date is after the series end date."
                                : "The end date must not be before the first game.";
                    default -> "This recurrence is invalid.";
                };
        return new RecurrenceInvalidError(message, e.getField(), e.getCode());
    }

    private static Object mapSkipDateError(RuntimeException e) {
        return switch (e) {
            case GameSeriesNotFoundException nf -> new GameSeriesNotFoundError(nf.getMessage(), nf.getSeriesId());
            case InsufficientGroupRoleException ir -> new InsufficientGroupRoleError(ir.getMessage(), ir.getGroupId());
            case GroupArchivedException ga -> new GroupArchivedError(ga.getMessage(), ga.getGroupId());
            case OccurrenceAlreadyMaterializedException am ->
                new OccurrenceAlreadyMaterializedError(am.getMessage(), am.getSeriesId(), am.getOccurrenceDate());
            default -> throw e;
        };
    }
}
