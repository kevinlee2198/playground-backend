package com.wilton.playground.statistic.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.controller.dto.error.GameNotFoundError;
import com.wilton.playground.common.controller.dto.error.InvalidSportTypeError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.statistic.controller.dto.SaveVolleyballStatisticsBulkInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveVolleyballStatisticsBulkResponseGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveVolleyballStatisticsInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveVolleyballStatisticsResponseGraphQLDto;
import com.wilton.playground.statistic.controller.dto.VolleyballStatisticsFilterInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.VolleyballStatisticsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.VolleyballStatisticsSortInputGraphQLDto;
import com.wilton.playground.statistic.domain.volleyball.VolleyballStatistics;
import com.wilton.playground.statistic.exception.InvalidSportTypeException;
import com.wilton.playground.statistic.service.VolleyballStatisticsService;
import com.wilton.playground.statistic.service.dto.VolleyballStatisticsSaveRequest;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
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
public class VolleyballStatisticsController extends AbstractStatisticController {
    private final VolleyballStatisticsService volleyballStatisticsService;

    @Autowired
    public VolleyballStatisticsController(
            VolleyballStatisticsService volleyballStatisticsService,
            PlayerService playerService,
            GameService gameService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            ConversionService conversionService) {
        super(playerService, gameService, gameGraphQLDtoFactory, conversionService);
        this.volleyballStatisticsService = volleyballStatisticsService;
    }

    @QueryMapping
    public Window<VolleyballStatisticsGraphQLDto> volleyballStatistics(
            @Argument VolleyballStatisticsFilterInputGraphQLDto input,
            @Argument List<VolleyballStatisticsSortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        if ((input.gameIds() == null || input.gameIds().isEmpty())
                && (input.playerIds() == null || input.playerIds().isEmpty())) {
            throw new IllegalArgumentException("At least one of gameIds or playerIds must be provided");
        }

        Sort sortObj = buildSort(sort);
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        Window<VolleyballStatistics> statistics = volleyballStatisticsService.getStatistics(
                input.gameIds(),
                input.playerIds(),
                new Scrollable(position, limit, sortObj),
                principal,
                blockedUserContext);
        return statistics.map(stat -> conversionService.convert(stat, VolleyballStatisticsGraphQLDto.class));
    }

    @BatchMapping(typeName = "VolleyballStatistics", field = "player")
    public Map<VolleyballStatisticsGraphQLDto, PlayerGraphQLDto> player(
            List<VolleyballStatisticsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapPlayer(statDtos, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "VolleyballStatistics", field = "game")
    public Map<VolleyballStatisticsGraphQLDto, GameGraphQLDto> game(
            List<VolleyballStatisticsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapGame(statDtos, principal, blockedUserContext);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object saveVolleyballStatistics(
            @Argument SaveVolleyballStatisticsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        try {
            VolleyballStatisticsSaveRequest request =
                    conversionService.convert(input, VolleyballStatisticsSaveRequest.class);
            VolleyballStatistics statistics =
                    volleyballStatisticsService.saveStatistics(request, principal, blockedUserContext);
            return new SaveVolleyballStatisticsResponseGraphQLDto(
                    conversionService.convert(statistics, VolleyballStatisticsGraphQLDto.class));
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (InvalidSportTypeException e) {
            return new InvalidSportTypeError(e.getMessage(), e.getExpectedSportType(), e.getActualSportType());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object saveVolleyballStatisticsBulk(
            @Argument SaveVolleyballStatisticsBulkInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        try {
            Long gameId = input.gameId();
            Set<VolleyballStatisticsSaveRequest> saveRequests = input.statistics().stream()
                    .map(dto -> conversionService.convert(dto, VolleyballStatisticsSaveRequest.class))
                    .peek(req -> req.setGameId(gameId))
                    .collect(Collectors.toSet());
            List<VolleyballStatistics> statistics =
                    volleyballStatisticsService.saveStatisticsBulk(saveRequests, principal, blockedUserContext);
            return new SaveVolleyballStatisticsBulkResponseGraphQLDto(statistics.stream()
                    .map(stat -> conversionService.convert(stat, VolleyballStatisticsGraphQLDto.class))
                    .toList());
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (InvalidSportTypeException e) {
            return new InvalidSportTypeError(e.getMessage(), e.getExpectedSportType(), e.getActualSportType());
        }
    }
}
