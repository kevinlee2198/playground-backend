package com.wilton.playground.league.casual.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.league.casual.controller.dto.GameSeriesGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GameSeriesOccurrenceGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.OccurrenceRsvpGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.OccurrenceRsvpTargetInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.RemoveOccurrenceRsvpResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.UpsertOccurrenceRsvpInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.UpsertOccurrenceRsvpResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.WithdrawFromOccurrenceResponseGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.error.GameNotScheduledError;
import com.wilton.playground.league.casual.controller.dto.error.GameSeriesEndedError;
import com.wilton.playground.league.casual.controller.dto.error.GameSeriesNotFoundError;
import com.wilton.playground.league.casual.controller.dto.error.GroupArchivedError;
import com.wilton.playground.league.casual.controller.dto.error.InvalidOccurrenceDateError;
import com.wilton.playground.league.casual.controller.dto.error.OccurrenceAlreadyMaterializedError;
import com.wilton.playground.league.casual.controller.dto.error.OccurrenceAlreadyStartedError;
import com.wilton.playground.league.casual.controller.dto.error.OccurrenceNotMaterializedError;
import com.wilton.playground.league.casual.controller.dto.error.OccurrenceRsvpNotFoundError;
import com.wilton.playground.league.casual.controller.dto.error.OccurrenceSkippedError;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.OccurrenceRsvp;
import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.OccurrenceRsvpService;
import com.wilton.playground.league.casual.service.dto.SeriesDate;
import com.wilton.playground.league.casual.service.dto.UpsertOccurrenceRsvpRequest;
import com.wilton.playground.league.casual.service.dto.UpsertOccurrenceRsvpResult;
import com.wilton.playground.league.casual.service.dto.WithdrawalResult;
import com.wilton.playground.league.competition.controller.BatchUserResolver;
import com.wilton.playground.league.exception.GameNotScheduledException;
import com.wilton.playground.league.exception.GameSeriesEndedException;
import com.wilton.playground.league.exception.GameSeriesNotFoundException;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.InvalidOccurrenceDateException;
import com.wilton.playground.league.exception.OccurrenceAlreadyMaterializedException;
import com.wilton.playground.league.exception.OccurrenceAlreadyStartedException;
import com.wilton.playground.league.exception.OccurrenceNotMaterializedException;
import com.wilton.playground.league.exception.OccurrenceRsvpNotFoundException;
import com.wilton.playground.league.exception.OccurrenceSkippedException;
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
public class OccurrenceRsvpController {

    private final OccurrenceRsvpService occurrenceRsvpService;
    private final GameSeriesService gameSeriesService;
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;

    @Autowired
    public OccurrenceRsvpController(
            OccurrenceRsvpService occurrenceRsvpService,
            GameSeriesService gameSeriesService,
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService) {
        this.occurrenceRsvpService = occurrenceRsvpService;
        this.gameSeriesService = gameSeriesService;
        this.playgroundUserService = playgroundUserService;
        this.conversionService = conversionService;
    }

    // ============================================================================
    // Mutations
    // ============================================================================

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object upsertOccurrenceRsvp(
            @Argument UpsertOccurrenceRsvpInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            UpsertOccurrenceRsvpResult result = occurrenceRsvpService.upsertOccurrenceRsvp(
                    new UpsertOccurrenceRsvpRequest(
                            input.seriesId(), input.occurrenceDate(), input.answer(), input.guestName()),
                    principal);
            return new UpsertOccurrenceRsvpResponseGraphQLDto(toDto(result.rsvp()), result.wasWaitlisted());
        } catch (RuntimeException e) {
            return mapOccurrenceError(e);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeOccurrenceRsvp(
            @Argument OccurrenceRsvpTargetInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            OccurrenceRsvp rsvp =
                    occurrenceRsvpService.removeOccurrenceRsvp(input.seriesId(), input.occurrenceDate(), principal);
            return new RemoveOccurrenceRsvpResponseGraphQLDto(rsvp == null ? null : toDto(rsvp));
        } catch (RuntimeException e) {
            return mapOccurrenceError(e);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object withdrawFromOccurrence(
            @Argument OccurrenceRsvpTargetInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            WithdrawalResult result =
                    occurrenceRsvpService.withdrawFromOccurrence(input.seriesId(), input.occurrenceDate(), principal);
            return new WithdrawFromOccurrenceResponseGraphQLDto(toDto(result.rsvp()), result.promotedUserId());
        } catch (GameSeriesNotFoundException e) {
            return new GameSeriesNotFoundError(e.getMessage(), e.getSeriesId());
        } catch (GroupArchivedException e) {
            return new GroupArchivedError(e.getMessage(), e.getGroupId());
        } catch (OccurrenceNotMaterializedException e) {
            return new OccurrenceNotMaterializedError(e.getMessage(), e.getSeriesId(), e.getOccurrenceDate());
        } catch (GameNotScheduledException e) {
            return new GameNotScheduledError(e.getMessage(), e.getGameId(), e.getStatus());
        } catch (OccurrenceAlreadyStartedException e) {
            return new OccurrenceAlreadyStartedError(
                    e.getMessage(), e.getSeriesId(), e.getOccurrenceDate(), e.getStartInstant());
        } catch (OccurrenceRsvpNotFoundException e) {
            return new OccurrenceRsvpNotFoundError(e.getMessage(), e.getSeriesId(), e.getOccurrenceDate());
        }
    }

    // ============================================================================
    // Field resolvers
    // ============================================================================

    /** No per-row auth: the parent occurrence only resolves for members of its group. */
    @BatchMapping(typeName = "GameSeriesOccurrence", field = "rsvps")
    public Map<GameSeriesOccurrenceGraphQLDto, List<OccurrenceRsvpGraphQLDto>> rsvps(
            List<GameSeriesOccurrenceGraphQLDto> occurrences) {
        Map<SeriesDate, List<OccurrenceRsvp>> rows = occurrenceRsvpService.findForOccurrences(keys(occurrences));
        Map<GameSeriesOccurrenceGraphQLDto, List<OccurrenceRsvpGraphQLDto>> result = new HashMap<>();
        for (GameSeriesOccurrenceGraphQLDto occurrence : occurrences) {
            result.put(
                    occurrence,
                    rows.getOrDefault(key(occurrence), List.of()).stream()
                            .map(this::toDto)
                            .toList());
        }
        return result;
    }

    @BatchMapping(typeName = "GameSeriesOccurrence", field = "myRsvp")
    public Map<GameSeriesOccurrenceGraphQLDto, OccurrenceRsvpGraphQLDto> myRsvp(
            List<GameSeriesOccurrenceGraphQLDto> occurrences,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<SeriesDate, OccurrenceRsvp> mine =
                occurrenceRsvpService.findMineForOccurrences(keys(occurrences), effective(principal));
        Map<GameSeriesOccurrenceGraphQLDto, OccurrenceRsvpGraphQLDto> result = new HashMap<>();
        for (GameSeriesOccurrenceGraphQLDto occurrence : occurrences) {
            OccurrenceRsvp rsvp = mine.get(key(occurrence));
            result.put(occurrence, rsvp == null ? null : toDto(rsvp));
        }
        return result;
    }

    @BatchMapping(typeName = "OccurrenceRsvp", field = "user")
    public Map<OccurrenceRsvpGraphQLDto, UserGraphQLDto> rsvpUser(
            List<OccurrenceRsvpGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return BatchUserResolver.resolveBatch(
                sources, OccurrenceRsvpGraphQLDto::userId, principal, playgroundUserService, conversionService);
    }

    @BatchMapping(typeName = "OccurrenceRsvp", field = "series")
    public Map<OccurrenceRsvpGraphQLDto, GameSeriesGraphQLDto> rsvpSeries(
            List<OccurrenceRsvpGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> seriesIds = new HashSet<>();
        for (OccurrenceRsvpGraphQLDto source : sources) {
            seriesIds.add(source.seriesId());
        }
        Map<Long, GameSeries> readable = gameSeriesService.findReadableByIds(seriesIds, effective(principal));
        Map<OccurrenceRsvpGraphQLDto, GameSeriesGraphQLDto> result = new HashMap<>();
        for (OccurrenceRsvpGraphQLDto source : sources) {
            GameSeries series = readable.get(source.seriesId());
            result.put(source, series == null ? null : conversionService.convert(series, GameSeriesGraphQLDto.class));
        }
        return result;
    }

    @BatchMapping(typeName = "WithdrawFromOccurrenceResponse", field = "promotedUser")
    public Map<WithdrawFromOccurrenceResponseGraphQLDto, UserGraphQLDto> promotedUser(
            List<WithdrawFromOccurrenceResponseGraphQLDto> sources,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return BatchUserResolver.resolveBatch(
                sources,
                WithdrawFromOccurrenceResponseGraphQLDto::promotedUserId,
                principal,
                playgroundUserService,
                conversionService);
    }

    // ============================================================================
    // Helpers
    // ============================================================================

    private OccurrenceRsvpGraphQLDto toDto(OccurrenceRsvp rsvp) {
        return conversionService.convert(rsvp, OccurrenceRsvpGraphQLDto.class);
    }

    private static Set<SeriesDate> keys(List<GameSeriesOccurrenceGraphQLDto> occurrences) {
        Set<SeriesDate> keys = new HashSet<>();
        for (GameSeriesOccurrenceGraphQLDto occurrence : occurrences) {
            keys.add(key(occurrence));
        }
        return keys;
    }

    private static SeriesDate key(GameSeriesOccurrenceGraphQLDto occurrence) {
        return new SeriesDate(occurrence.series().getId(), occurrence.localOccurrenceDate());
    }

    private static PlaygroundPrincipal effective(PlaygroundPrincipal principal) {
        return principal != null ? principal : SecurityUtil.getAnonymousUser();
    }

    private static Object mapOccurrenceError(RuntimeException e) {
        return switch (e) {
            case GameSeriesNotFoundException nf -> new GameSeriesNotFoundError(nf.getMessage(), nf.getSeriesId());
            case GameSeriesEndedException en -> new GameSeriesEndedError(en.getMessage(), en.getSeriesId());
            case OccurrenceSkippedException sk ->
                new OccurrenceSkippedError(sk.getMessage(), sk.getSeriesId(), sk.getOccurrenceDate());
            case InvalidOccurrenceDateException inv ->
                new InvalidOccurrenceDateError(inv.getMessage(), inv.getSeriesId(), inv.getOccurrenceDate());
            case OccurrenceAlreadyStartedException st ->
                new OccurrenceAlreadyStartedError(
                        st.getMessage(), st.getSeriesId(), st.getOccurrenceDate(), st.getStartInstant());
            case OccurrenceAlreadyMaterializedException am ->
                new OccurrenceAlreadyMaterializedError(am.getMessage(), am.getSeriesId(), am.getOccurrenceDate());
            default -> throw e;
        };
    }
}
