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
import com.wilton.playground.statistic.controller.dto.BaseballFieldingStatsFilterInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.BaseballFieldingStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.BaseballFieldingStatsSortInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveBaseballFieldingStatsBulkInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveBaseballFieldingStatsBulkResponseGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveBaseballFieldingStatsInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveBaseballFieldingStatsResponseGraphQLDto;
import com.wilton.playground.statistic.domain.baseball.BaseballFieldingStats;
import com.wilton.playground.statistic.exception.InvalidSportTypeException;
import com.wilton.playground.statistic.service.BaseballFieldingStatsService;
import com.wilton.playground.statistic.service.dto.BaseballFieldingStatsSaveRequest;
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
public class BaseballFieldingStatsController extends AbstractStatisticController {
    private final BaseballFieldingStatsService baseballFieldingStatsService;

    @Autowired
    public BaseballFieldingStatsController(
            BaseballFieldingStatsService baseballFieldingStatsService,
            PlaygroundUserRepository playgroundUserRepository,
            GameService gameService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            ConversionService conversionService,
            HiddenUsers hiddenUsers) {
        super(playgroundUserRepository, gameService, gameGraphQLDtoFactory, conversionService, hiddenUsers);
        this.baseballFieldingStatsService = baseballFieldingStatsService;
    }

    @QueryMapping
    public Window<BaseballFieldingStatsGraphQLDto> baseballFieldingStats(
            @Argument @Valid BaseballFieldingStatsFilterInputGraphQLDto input,
            @Argument List<BaseballFieldingStatsSortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        requireGameOrUserIds(input.gameIds(), input.userIds());

        Sort sortObj = buildSort(sort);
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Set<Long> linkGrantedGameIds = linkGrants(input.shareTokens());

        Window<BaseballFieldingStats> stats = baseballFieldingStatsService.getStats(
                input.gameIds(),
                input.userIds(),
                new Scrollable(position, limit, sortObj),
                principal,
                blockedUserContext,
                linkGrantedGameIds);
        return markLinkGranted(
                stats.map(s -> conversionService.convert(s, BaseballFieldingStatsGraphQLDto.class)),
                linkGrantedGameIds);
    }

    @BatchMapping(typeName = "BaseballFieldingStats", field = "user")
    public Map<BaseballFieldingStatsGraphQLDto, Object> user(
            List<BaseballFieldingStatsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapUser(statDtos, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "BaseballFieldingStats", field = "game")
    public Map<BaseballFieldingStatsGraphQLDto, GameGraphQLDto> game(
            List<BaseballFieldingStatsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapGame(statDtos, principal, blockedUserContext);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object saveBaseballFieldingStats(
            @Argument SaveBaseballFieldingStatsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        try {
            BaseballFieldingStatsSaveRequest request =
                    conversionService.convert(input, BaseballFieldingStatsSaveRequest.class);
            BaseballFieldingStats stats =
                    baseballFieldingStatsService.saveStats(request, principal, blockedUserContext);
            return new SaveBaseballFieldingStatsResponseGraphQLDto(
                    conversionService.convert(stats, BaseballFieldingStatsGraphQLDto.class));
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
    public Object saveBaseballFieldingStatsBulk(
            @Argument SaveBaseballFieldingStatsBulkInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        try {
            Long gameId = input.gameId();
            List<BaseballFieldingStatsSaveRequest> saveRequests = input.fieldingStats().stream()
                    .map(dto -> conversionService.convert(dto, BaseballFieldingStatsSaveRequest.class))
                    .peek(req -> req.setGameId(gameId))
                    .toList();
            List<BaseballFieldingStats> statsList =
                    baseballFieldingStatsService.saveStatsBulk(saveRequests, principal, blockedUserContext);
            return new SaveBaseballFieldingStatsBulkResponseGraphQLDto(statsList.stream()
                    .map(s -> conversionService.convert(s, BaseballFieldingStatsGraphQLDto.class))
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
