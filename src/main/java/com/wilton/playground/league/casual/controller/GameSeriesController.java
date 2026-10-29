package com.wilton.playground.league.casual.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameMetadataResponseFactory;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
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
import com.wilton.playground.league.casual.rrule.WeeklyRecurrences;
import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.casual.service.dto.CreateGameSeriesRequest;
import com.wilton.playground.league.casual.service.dto.GameSeriesOccurrence;
import com.wilton.playground.league.casual.service.dto.UpdateGameSeriesRequest;
import com.wilton.playground.league.competition.controller.dto.error.GameDefaultsRequiredError;
import com.wilton.playground.league.competition.controller.dto.error.GameDefaultsSportMismatchError;
import com.wilton.playground.league.competition.controller.dto.error.StaleWriteError;
import com.wilton.playground.league.exception.GameDefaultsRequiredException;
import com.wilton.playground.league.exception.GameDefaultsSportMismatchException;
import com.wilton.playground.league.exception.GameSeriesEndedException;
import com.wilton.playground.league.exception.GameSeriesNotFoundException;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.exception.OccurrenceAlreadyMaterializedException;
import com.wilton.playground.league.exception.RecurrenceInvalidException;
import com.wilton.playground.league.exception.StaleWriteException;
import com.wilton.playground.league.shared.controller.converter.GameDefaultsToGameMetadataResponse;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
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
public class GameSeriesController {

    private final GameSeriesService gameSeriesService;
    private final GroupService groupService;
    private final ConversionService conversionService;
    private final GameMetadataResponseFactory gameMetadataResponseFactory;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;
    private final RruleValidator rruleValidator;

    @Autowired
    public GameSeriesController(
            GameSeriesService gameSeriesService,
            GroupService groupService,
            ConversionService conversionService,
            GameMetadataResponseFactory gameMetadataResponseFactory,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            RruleValidator rruleValidator) {
        this.gameSeriesService = gameSeriesService;
        this.groupService = groupService;
        this.conversionService = conversionService;
        this.gameMetadataResponseFactory = gameMetadataResponseFactory;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
        this.rruleValidator = rruleValidator;
    }

    // ============================================================================
    // Mutations
    // ============================================================================

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createGameSeries(
            @Argument CreateGameSeriesInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameSeries series = gameSeriesService.createGameSeries(
                    conversionService.convert(input, CreateGameSeriesRequest.class), principal);
            return new CreateGameSeriesResponseGraphQLDto(toDto(series));
        } catch (GroupNotFoundException e) {
            return new GroupNotFoundError(e.getMessage(), input.groupId());
        } catch (InsufficientGroupRoleException e) {
            return new InsufficientGroupRoleError(e.getMessage(), e.getGroupId());
        } catch (GroupArchivedException e) {
            return new GroupArchivedError(e.getMessage(), e.getGroupId());
        } catch (RecurrenceInvalidException e) {
            return recurrenceInvalidError(e);
        } catch (GameDefaultsRequiredException e) {
            return new GameDefaultsRequiredError(
                    e.getMessage(),
                    e.getSportType(),
                    e.getSupportedSports().stream().sorted().toList());
        } catch (GameDefaultsSportMismatchException e) {
            return new GameDefaultsSportMismatchError(e.getMessage(), e.getExpectedSport(), e.getProvidedSport());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateGameSeries(
            @Argument UpdateGameSeriesInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            GameSeries series = gameSeriesService.updateGameSeries(
                    conversionService.convert(input, UpdateGameSeriesRequest.class), principal);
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
        } catch (GameDefaultsSportMismatchException e) {
            return new GameDefaultsSportMismatchError(e.getMessage(), e.getExpectedSport(), e.getProvidedSport());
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

    // ============================================================================
    // Field resolvers
    // ============================================================================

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
                .findForGroup(source.getId(), status, scrollable, effective(principal))
                .map(this::toDto);
    }

    /**
     * Deliberately skips Cerbos: a {@code GroupGraphQLDto} only reaches a caller who passed the group's member-only
     * read gate (group.yaml and game_series.yaml read rules are identical). Any new path that exposes a
     * GroupGraphQLDto to non-members must stay gated, or this field leaks series.
     */
    @SchemaMapping(typeName = "Group", field = "series")
    public GameSeriesGraphQLDto groupSeries(GroupGraphQLDto source, @Argument Long id) {
        return gameSeriesService
                .findInGroup(id, source.getId())
                .map(this::toDto)
                .orElse(null);
    }

    @SchemaMapping(typeName = "GameSeries", field = "gameDefaults")
    public Object gameDefaults(GameSeriesGraphQLDto source) {
        return GameDefaultsToGameMetadataResponse.toResponse(gameMetadataResponseFactory, source.getGameDefaults());
    }

    /** No auth filter: a series only resolves for members of its group, so its group is readable. */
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

    /**
     * Parsed in the group's timezone, so {@code untilDate} and the default {@code byDay} are local. One
     * stored rule failing {@code parse()} (or a missing group) fails the whole batch; unreachable,
     * because rules are validated when written and series never outlive their group.
     */
    @BatchMapping(typeName = "GameSeries", field = "recurrence")
    public Map<GameSeriesGraphQLDto, WeeklyRecurrenceGraphQLDto> recurrence(List<GameSeriesGraphQLDto> sources) {
        Set<Long> groupIds =
                sources.stream().map(GameSeriesGraphQLDto::getGroupId).collect(Collectors.toSet());
        Map<Long, ZoneId> zonesByGroupId = new HashMap<>();
        for (Group group : groupService.findAllByIds(groupIds)) {
            zonesByGroupId.put(group.getId(), ZoneId.of(group.getTimezone()));
        }
        Map<GameSeriesGraphQLDto, WeeklyRecurrenceGraphQLDto> result = new HashMap<>();
        for (GameSeriesGraphQLDto series : sources) {
            WeeklyRecurrence recurrence = WeeklyRecurrences.fromSubset(
                    rruleValidator.parse(series.getRrule()),
                    series.getDtstart().atZone(zonesByGroupId.get(series.getGroupId())));
            result.put(
                    series,
                    new WeeklyRecurrenceGraphQLDto(
                            recurrence.intervalWeeks(),
                            recurrence.byDay().stream().sorted().toList(),
                            recurrence.untilDate(),
                            recurrence.count()));
        }
        return result;
    }

    @SchemaMapping(typeName = "GameSeries", field = "upcomingOccurrences")
    public List<GameSeriesOccurrenceGraphQLDto> upcomingOccurrences(
            GameSeriesGraphQLDto source,
            @Argument LocalDate from,
            @Argument LocalDate to,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        List<GameSeriesOccurrence> occurrences =
                gameSeriesService.upcomingOccurrences(source.getId(), from, to, effective(principal));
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

    // ============================================================================
    // Helpers
    // ============================================================================

    private GameSeriesGraphQLDto toDto(GameSeries series) {
        return conversionService.convert(series, GameSeriesGraphQLDto.class);
    }

    private static PlaygroundPrincipal effective(PlaygroundPrincipal principal) {
        return principal != null ? principal : SecurityUtil.getAnonymousUser();
    }

    /** Fixed copy per (field, code); the exception message is never exposed. */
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
