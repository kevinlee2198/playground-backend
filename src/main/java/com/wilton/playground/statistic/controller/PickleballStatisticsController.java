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
import com.wilton.playground.statistic.controller.dto.PickleballStatisticsFilterInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.PickleballStatisticsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.PickleballStatisticsSortInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SavePickleballStatisticsBulkInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SavePickleballStatisticsBulkResponseGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SavePickleballStatisticsInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SavePickleballStatisticsResponseGraphQLDto;
import com.wilton.playground.statistic.domain.pickleball.PickleballStatistics;
import com.wilton.playground.statistic.exception.InvalidSportTypeException;
import com.wilton.playground.statistic.service.PickleballStatisticsService;
import com.wilton.playground.statistic.service.dto.PickleballStatisticsSaveRequest;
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
public class PickleballStatisticsController extends AbstractStatisticController {
    private final PickleballStatisticsService pickleballStatisticsService;

    @Autowired
    public PickleballStatisticsController(
            PickleballStatisticsService pickleballStatisticsService,
            PlayerService playerService,
            GameService gameService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            ConversionService conversionService) {
        super(playerService, gameService, gameGraphQLDtoFactory, conversionService);
        this.pickleballStatisticsService = pickleballStatisticsService;
    }

    @QueryMapping
    public Window<PickleballStatisticsGraphQLDto> pickleballStatistics(
            @Argument PickleballStatisticsFilterInputGraphQLDto input,
            @Argument List<PickleballStatisticsSortInputGraphQLDto> sort,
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

        Window<PickleballStatistics> statistics = pickleballStatisticsService.getStatistics(
                input.gameIds(),
                input.playerIds(),
                new Scrollable(position, limit, sortObj),
                principal,
                blockedUserContext);
        return statistics.map(stat -> conversionService.convert(stat, PickleballStatisticsGraphQLDto.class));
    }

    @BatchMapping(typeName = "PickleballStatistics", field = "player")
    public Map<PickleballStatisticsGraphQLDto, PlayerGraphQLDto> player(
            List<PickleballStatisticsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapPlayer(statDtos, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "PickleballStatistics", field = "game")
    public Map<PickleballStatisticsGraphQLDto, GameGraphQLDto> game(
            List<PickleballStatisticsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapGame(statDtos, principal, blockedUserContext);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object savePickleballStatistics(
            @Argument SavePickleballStatisticsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        try {
            PickleballStatisticsSaveRequest request =
                    conversionService.convert(input, PickleballStatisticsSaveRequest.class);
            PickleballStatistics statistics =
                    pickleballStatisticsService.saveStatistics(request, principal, blockedUserContext);
            return new SavePickleballStatisticsResponseGraphQLDto(
                    conversionService.convert(statistics, PickleballStatisticsGraphQLDto.class));
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (InvalidSportTypeException e) {
            return new InvalidSportTypeError(e.getMessage(), e.getExpectedSportType(), e.getActualSportType());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object savePickleballStatisticsBulk(
            @Argument SavePickleballStatisticsBulkInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        try {
            Long gameId = input.gameId();
            Set<PickleballStatisticsSaveRequest> saveRequests = input.statistics().stream()
                    .map(dto -> conversionService.convert(dto, PickleballStatisticsSaveRequest.class))
                    .peek(req -> req.setGameId(gameId))
                    .collect(Collectors.toSet());
            List<PickleballStatistics> statistics =
                    pickleballStatisticsService.saveStatisticsBulk(saveRequests, principal, blockedUserContext);
            return new SavePickleballStatisticsBulkResponseGraphQLDto(statistics.stream()
                    .map(stat -> conversionService.convert(stat, PickleballStatisticsGraphQLDto.class))
                    .toList());
        } catch (ResourceNotFoundException e) {
            return new GameNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        } catch (InvalidSportTypeException e) {
            return new InvalidSportTypeError(e.getMessage(), e.getExpectedSportType(), e.getActualSportType());
        }
    }
}
