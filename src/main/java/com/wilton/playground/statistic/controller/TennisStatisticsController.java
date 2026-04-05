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
import com.wilton.playground.statistic.controller.dto.SaveTennisStatisticsBulkInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveTennisStatisticsBulkResponseGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveTennisStatisticsInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveTennisStatisticsResponseGraphQLDto;
import com.wilton.playground.statistic.controller.dto.TennisStatisticsFilterInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.TennisStatisticsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.TennisStatisticsSortInputGraphQLDto;
import com.wilton.playground.statistic.domain.tennis.TennisStatistics;
import com.wilton.playground.statistic.exception.InvalidSportTypeException;
import com.wilton.playground.statistic.service.TennisStatisticsService;
import com.wilton.playground.statistic.service.dto.TennisStatisticsSaveRequest;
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
public class TennisStatisticsController extends AbstractStatisticController {
    private final TennisStatisticsService tennisStatisticsService;

    @Autowired
    public TennisStatisticsController(
            TennisStatisticsService tennisStatisticsService,
            PlayerService playerService,
            GameService gameService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            ConversionService conversionService) {
        super(playerService, gameService, gameGraphQLDtoFactory, conversionService);
        this.tennisStatisticsService = tennisStatisticsService;
    }

    @QueryMapping
    public Window<TennisStatisticsGraphQLDto> tennisStatistics(
            @Argument TennisStatisticsFilterInputGraphQLDto input,
            @Argument List<TennisStatisticsSortInputGraphQLDto> sort,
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

        Window<TennisStatistics> statistics = tennisStatisticsService.getStatistics(
                input.gameIds(),
                input.playerIds(),
                new Scrollable(position, limit, sortObj),
                principal,
                blockedUserContext);
        return statistics.map(stat -> conversionService.convert(stat, TennisStatisticsGraphQLDto.class));
    }

    @BatchMapping(typeName = "TennisStatistics", field = "player")
    public Map<TennisStatisticsGraphQLDto, PlayerGraphQLDto> player(
            List<TennisStatisticsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapPlayer(statDtos, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "TennisStatistics", field = "game")
    public Map<TennisStatisticsGraphQLDto, GameGraphQLDto> game(
            List<TennisStatisticsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapGame(statDtos, principal, blockedUserContext);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object saveTennisStatistics(
            @Argument SaveTennisStatisticsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        try {
            TennisStatisticsSaveRequest request = conversionService.convert(input, TennisStatisticsSaveRequest.class);
            TennisStatistics statistics =
                    tennisStatisticsService.saveStatistics(request, principal, blockedUserContext);
            return new SaveTennisStatisticsResponseGraphQLDto(
                    conversionService.convert(statistics, TennisStatisticsGraphQLDto.class));
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (InvalidSportTypeException e) {
            return new InvalidSportTypeError(e.getMessage(), e.getExpectedSportType(), e.getActualSportType());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object saveTennisStatisticsBulk(
            @Argument SaveTennisStatisticsBulkInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        try {
            Long gameId = input.gameId();
            Set<TennisStatisticsSaveRequest> saveRequests = input.statistics().stream()
                    .map(dto -> conversionService.convert(dto, TennisStatisticsSaveRequest.class))
                    .peek(req -> req.setGameId(gameId))
                    .collect(Collectors.toSet());
            List<TennisStatistics> statistics =
                    tennisStatisticsService.saveStatisticsBulk(saveRequests, principal, blockedUserContext);
            return new SaveTennisStatisticsBulkResponseGraphQLDto(statistics.stream()
                    .map(stat -> conversionService.convert(stat, TennisStatisticsGraphQLDto.class))
                    .toList());
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (InvalidSportTypeException e) {
            return new InvalidSportTypeError(e.getMessage(), e.getExpectedSportType(), e.getActualSportType());
        }
    }
}
