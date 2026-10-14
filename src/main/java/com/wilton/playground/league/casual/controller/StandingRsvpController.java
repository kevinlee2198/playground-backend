package com.wilton.playground.league.casual.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.league.casual.controller.dto.GameSeriesGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.RemoveStandingRsvpResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.StandingRsvpGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.UpsertStandingRsvpInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.UpsertStandingRsvpResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.error.GameSeriesEndedError;
import com.wilton.playground.league.casual.controller.dto.error.GameSeriesNotFoundError;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.StandingRsvp;
import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.StandingRsvpService;
import com.wilton.playground.league.casual.service.dto.UpsertStandingRsvpRequest;
import com.wilton.playground.league.competition.controller.BatchUserResolver;
import com.wilton.playground.league.exception.GameSeriesEndedException;
import com.wilton.playground.league.exception.GameSeriesNotFoundException;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class StandingRsvpController {

    private final StandingRsvpService standingRsvpService;
    private final GameSeriesService gameSeriesService;
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;

    @Autowired
    public StandingRsvpController(
            StandingRsvpService standingRsvpService,
            GameSeriesService gameSeriesService,
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService) {
        this.standingRsvpService = standingRsvpService;
        this.gameSeriesService = gameSeriesService;
        this.playgroundUserService = playgroundUserService;
        this.conversionService = conversionService;
    }

    // ============================================================================
    // Mutations
    // ============================================================================

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object upsertStandingRsvp(
            @Argument UpsertStandingRsvpInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            StandingRsvp standing = standingRsvpService.upsertStandingRsvp(
                    new UpsertStandingRsvpRequest(input.seriesId(), input.defaultStatus(), input.startsFromDate()),
                    principal);
            return new UpsertStandingRsvpResponseGraphQLDto(toDto(standing));
        } catch (GameSeriesNotFoundException e) {
            return new GameSeriesNotFoundError(e.getMessage(), e.getSeriesId());
        } catch (GameSeriesEndedException e) {
            return new GameSeriesEndedError(e.getMessage(), e.getSeriesId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeStandingRsvp(@Argument Long seriesId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            return new RemoveStandingRsvpResponseGraphQLDto(
                    standingRsvpService.removeStandingRsvp(seriesId, principal));
        } catch (GameSeriesNotFoundException e) {
            return new GameSeriesNotFoundError(e.getMessage(), e.getSeriesId());
        }
    }

    // ============================================================================
    // Field resolvers
    // ============================================================================

    @BatchMapping(typeName = "GameSeries", field = "myStandingRsvp")
    public Map<GameSeriesGraphQLDto, StandingRsvpGraphQLDto> myStandingRsvp(
            List<GameSeriesGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> seriesIds = new HashSet<>();
        for (GameSeriesGraphQLDto source : sources) {
            seriesIds.add(source.getId());
        }
        Map<Long, StandingRsvp> mine = standingRsvpService.findMineForSeries(seriesIds, effective(principal));
        Map<GameSeriesGraphQLDto, StandingRsvpGraphQLDto> result = new HashMap<>();
        for (GameSeriesGraphQLDto source : sources) {
            StandingRsvp standing = mine.get(source.getId());
            result.put(source, standing == null ? null : toDto(standing));
        }
        return result;
    }

    @BatchMapping(typeName = "StandingRsvp", field = "user")
    public Map<StandingRsvpGraphQLDto, UserGraphQLDto> standingUser(
            List<StandingRsvpGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return BatchUserResolver.resolveBatch(
                sources, StandingRsvpGraphQLDto::userId, principal, playgroundUserService, conversionService);
    }

    @BatchMapping(typeName = "StandingRsvp", field = "series")
    public Map<StandingRsvpGraphQLDto, GameSeriesGraphQLDto> standingSeries(
            List<StandingRsvpGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> seriesIds = new HashSet<>();
        for (StandingRsvpGraphQLDto source : sources) {
            seriesIds.add(source.seriesId());
        }
        Map<Long, GameSeries> readable = gameSeriesService.findReadableByIds(seriesIds, effective(principal));
        Map<StandingRsvpGraphQLDto, GameSeriesGraphQLDto> result = new HashMap<>();
        for (StandingRsvpGraphQLDto source : sources) {
            GameSeries series = readable.get(source.seriesId());
            result.put(source, series == null ? null : conversionService.convert(series, GameSeriesGraphQLDto.class));
        }
        return result;
    }

    private StandingRsvpGraphQLDto toDto(StandingRsvp standing) {
        return conversionService.convert(standing, StandingRsvpGraphQLDto.class);
    }

    private static PlaygroundPrincipal effective(PlaygroundPrincipal principal) {
        return principal != null ? principal : SecurityUtil.getAnonymousUser();
    }
}
