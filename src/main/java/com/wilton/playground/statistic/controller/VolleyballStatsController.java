package com.wilton.playground.statistic.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.controller.dto.error.GameNotFoundError;
import com.wilton.playground.common.controller.dto.error.GameReadOnlyError;
import com.wilton.playground.common.controller.dto.error.InvalidSportTypeError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.controller.dto.SaveVolleyballStatsBulkInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveVolleyballStatsBulkResponseGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveVolleyballStatsInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveVolleyballStatsResponseGraphQLDto;
import com.wilton.playground.statistic.controller.dto.VolleyballStatsFilterInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.VolleyballStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.VolleyballStatsSortInputGraphQLDto;
import com.wilton.playground.statistic.domain.volleyball.VolleyballStats;
import com.wilton.playground.statistic.exception.InvalidSportTypeException;
import com.wilton.playground.statistic.service.VolleyballStatsService;
import com.wilton.playground.statistic.service.dto.VolleyballStatsSaveRequest;
import com.wilton.playground.user.controller.dto.HiddenUsers;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class VolleyballStatsController extends AbstractStatisticController {
    private final VolleyballStatsService volleyballStatsService;

    @Autowired
    public VolleyballStatsController(
            VolleyballStatsService volleyballStatsService,
            PlaygroundUserRepository playgroundUserRepository,
            GameService gameService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            ConversionService conversionService,
            HiddenUsers hiddenUsers) {
        super(playgroundUserRepository, gameService, gameGraphQLDtoFactory, conversionService, hiddenUsers);
        this.volleyballStatsService = volleyballStatsService;
    }

    @QueryMapping
    public Window<VolleyballStatsGraphQLDto> volleyballStats(
            @Argument @Valid VolleyballStatsFilterInputGraphQLDto input,
            @Argument List<VolleyballStatsSortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        requireGameOrUserIds(input.gameIds(), input.userIds());

        Sort sortObj = buildSort(sort);
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Set<Long> linkGrantedGameIds = linkGrants(input.shareTokens());

        Window<VolleyballStats> stats = volleyballStatsService.getStats(
                input.gameIds(),
                input.userIds(),
                new Scrollable(position, limit, sortObj),
                principal,
                blockedUserContext,
                linkGrantedGameIds);
        return markLinkGranted(
                stats.map(stat -> conversionService.convert(stat, VolleyballStatsGraphQLDto.class)),
                linkGrantedGameIds);
    }

    @BatchMapping(typeName = "VolleyballStats", field = "user")
    public Map<VolleyballStatsGraphQLDto, Object> user(
            List<VolleyballStatsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapUser(statDtos, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "VolleyballStats", field = "game")
    public Map<VolleyballStatsGraphQLDto, GameGraphQLDto> game(
            List<VolleyballStatsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapGame(statDtos, principal, blockedUserContext);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object saveVolleyballStats(
            @Argument SaveVolleyballStatsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        try {
            VolleyballStatsSaveRequest request = conversionService.convert(input, VolleyballStatsSaveRequest.class);
            VolleyballStats stats = volleyballStatsService.saveStats(request, principal, blockedUserContext);
            return new SaveVolleyballStatsResponseGraphQLDto(
                    conversionService.convert(stats, VolleyballStatsGraphQLDto.class));
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (InvalidSportTypeException e) {
            return new InvalidSportTypeError(e.getMessage(), e.getExpectedSportType(), e.getActualSportType());
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
        } catch (InvalidInputException e) {
            return invalidStatsInput(e);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object saveVolleyballStatsBulk(
            @Argument SaveVolleyballStatsBulkInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        try {
            Long gameId = input.gameId();
            List<VolleyballStatsSaveRequest> saveRequests = input.stats().stream()
                    .map(dto -> conversionService.convert(dto, VolleyballStatsSaveRequest.class))
                    .peek(req -> req.setGameId(gameId))
                    .toList();
            List<VolleyballStats> stats =
                    volleyballStatsService.saveStatsBulk(saveRequests, principal, blockedUserContext);
            return new SaveVolleyballStatsBulkResponseGraphQLDto(stats.stream()
                    .map(stat -> conversionService.convert(stat, VolleyballStatsGraphQLDto.class))
                    .toList());
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (InvalidSportTypeException e) {
            return new InvalidSportTypeError(e.getMessage(), e.getExpectedSportType(), e.getActualSportType());
        } catch (GameReadOnlyException e) {
            return new GameReadOnlyError(e.getMessage(), e.getGameId());
        } catch (InvalidInputException e) {
            return invalidStatsInput(e);
        }
    }
}
