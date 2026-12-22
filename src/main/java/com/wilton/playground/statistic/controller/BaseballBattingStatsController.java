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
import com.wilton.playground.statistic.controller.dto.BaseballBattingStatsFilterInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.BaseballBattingStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.BaseballBattingStatsSortInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveBaseballBattingStatsBulkInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveBaseballBattingStatsBulkResponseGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveBaseballBattingStatsInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveBaseballBattingStatsResponseGraphQLDto;
import com.wilton.playground.statistic.domain.baseball.BaseballBattingStats;
import com.wilton.playground.statistic.exception.InvalidSportTypeException;
import com.wilton.playground.statistic.service.BaseballBattingStatsService;
import com.wilton.playground.statistic.service.dto.BaseballBattingStatsSaveRequest;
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
public class BaseballBattingStatsController extends AbstractStatisticController {
    private final BaseballBattingStatsService baseballBattingStatsService;

    @Autowired
    public BaseballBattingStatsController(
            BaseballBattingStatsService baseballBattingStatsService,
            PlaygroundUserRepository playgroundUserRepository,
            GameService gameService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            ConversionService conversionService,
            HiddenUsers hiddenUsers) {
        super(playgroundUserRepository, gameService, gameGraphQLDtoFactory, conversionService, hiddenUsers);
        this.baseballBattingStatsService = baseballBattingStatsService;
    }

    @QueryMapping
    public Window<BaseballBattingStatsGraphQLDto> baseballBattingStats(
            @Argument @Valid BaseballBattingStatsFilterInputGraphQLDto input,
            @Argument List<BaseballBattingStatsSortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        requireGameOrUserIds(input.gameIds(), input.userIds());

        Sort sortObj = buildSort(sort);
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Set<Long> linkGrantedGameIds = linkGrants(input.shareTokens());

        Window<BaseballBattingStats> stats = baseballBattingStatsService.getStats(
                input.gameIds(),
                input.userIds(),
                new Scrollable(position, limit, sortObj),
                principal,
                blockedUserContext,
                linkGrantedGameIds);
        return markLinkGranted(
                stats.map(s -> conversionService.convert(s, BaseballBattingStatsGraphQLDto.class)), linkGrantedGameIds);
    }

    @BatchMapping(typeName = "BaseballBattingStats", field = "user")
    public Map<BaseballBattingStatsGraphQLDto, Object> user(
            List<BaseballBattingStatsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapUser(statDtos, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "BaseballBattingStats", field = "game")
    public Map<BaseballBattingStatsGraphQLDto, GameGraphQLDto> game(
            List<BaseballBattingStatsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapGame(statDtos, principal, blockedUserContext);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object saveBaseballBattingStats(
            @Argument SaveBaseballBattingStatsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        try {
            BaseballBattingStatsSaveRequest request =
                    conversionService.convert(input, BaseballBattingStatsSaveRequest.class);
            BaseballBattingStats stats = baseballBattingStatsService.saveStats(request, principal, blockedUserContext);
            return new SaveBaseballBattingStatsResponseGraphQLDto(
                    conversionService.convert(stats, BaseballBattingStatsGraphQLDto.class));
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
    public Object saveBaseballBattingStatsBulk(
            @Argument SaveBaseballBattingStatsBulkInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        try {
            Long gameId = input.gameId();
            List<BaseballBattingStatsSaveRequest> saveRequests = input.battingStats().stream()
                    .map(dto -> conversionService.convert(dto, BaseballBattingStatsSaveRequest.class))
                    .peek(req -> req.setGameId(gameId))
                    .toList();
            List<BaseballBattingStats> statsList =
                    baseballBattingStatsService.saveStatsBulk(saveRequests, principal, blockedUserContext);
            return new SaveBaseballBattingStatsBulkResponseGraphQLDto(statsList.stream()
                    .map(s -> conversionService.convert(s, BaseballBattingStatsGraphQLDto.class))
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
