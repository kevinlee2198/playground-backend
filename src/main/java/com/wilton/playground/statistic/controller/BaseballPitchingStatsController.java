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
import com.wilton.playground.statistic.controller.dto.BaseballPitchingStatsFilterInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.BaseballPitchingStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.BaseballPitchingStatsSortInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveBaseballPitchingStatsBulkInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveBaseballPitchingStatsBulkResponseGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveBaseballPitchingStatsInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveBaseballPitchingStatsResponseGraphQLDto;
import com.wilton.playground.statistic.domain.baseball.BaseballPitchingStats;
import com.wilton.playground.statistic.exception.InvalidSportTypeException;
import com.wilton.playground.statistic.service.BaseballPitchingStatsService;
import com.wilton.playground.statistic.service.dto.BaseballPitchingStatsSaveRequest;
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
public class BaseballPitchingStatsController extends AbstractStatisticController {
    private final BaseballPitchingStatsService baseballPitchingStatsService;

    @Autowired
    public BaseballPitchingStatsController(
            BaseballPitchingStatsService baseballPitchingStatsService,
            PlaygroundUserRepository playgroundUserRepository,
            GameService gameService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            ConversionService conversionService,
            HiddenUsers hiddenUsers) {
        super(playgroundUserRepository, gameService, gameGraphQLDtoFactory, conversionService, hiddenUsers);
        this.baseballPitchingStatsService = baseballPitchingStatsService;
    }

    @QueryMapping
    public Window<BaseballPitchingStatsGraphQLDto> baseballPitchingStats(
            @Argument @Valid BaseballPitchingStatsFilterInputGraphQLDto input,
            @Argument List<BaseballPitchingStatsSortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        requireGameOrUserIds(input.gameIds(), input.userIds());

        Sort sortObj = buildSort(sort);
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Set<Long> linkGrantedGameIds = linkGrants(input.shareTokens());

        Window<BaseballPitchingStats> stats = baseballPitchingStatsService.getStats(
                input.gameIds(),
                input.userIds(),
                new Scrollable(position, limit, sortObj),
                principal,
                blockedUserContext,
                linkGrantedGameIds);
        return markLinkGranted(
                stats.map(s -> conversionService.convert(s, BaseballPitchingStatsGraphQLDto.class)),
                linkGrantedGameIds);
    }

    @BatchMapping(typeName = "BaseballPitchingStats", field = "user")
    public Map<BaseballPitchingStatsGraphQLDto, Object> user(
            List<BaseballPitchingStatsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapUser(statDtos, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "BaseballPitchingStats", field = "game")
    public Map<BaseballPitchingStatsGraphQLDto, GameGraphQLDto> game(
            List<BaseballPitchingStatsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapGame(statDtos, principal, blockedUserContext);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object saveBaseballPitchingStats(
            @Argument SaveBaseballPitchingStatsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        try {
            BaseballPitchingStatsSaveRequest request =
                    conversionService.convert(input, BaseballPitchingStatsSaveRequest.class);
            BaseballPitchingStats stats =
                    baseballPitchingStatsService.saveStats(request, principal, blockedUserContext);
            return new SaveBaseballPitchingStatsResponseGraphQLDto(
                    conversionService.convert(stats, BaseballPitchingStatsGraphQLDto.class));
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
    public Object saveBaseballPitchingStatsBulk(
            @Argument SaveBaseballPitchingStatsBulkInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        try {
            Long gameId = input.gameId();
            List<BaseballPitchingStatsSaveRequest> saveRequests = input.pitchingStats().stream()
                    .map(dto -> conversionService.convert(dto, BaseballPitchingStatsSaveRequest.class))
                    .peek(req -> req.setGameId(gameId))
                    .toList();
            List<BaseballPitchingStats> statsList =
                    baseballPitchingStatsService.saveStatsBulk(saveRequests, principal, blockedUserContext);
            return new SaveBaseballPitchingStatsBulkResponseGraphQLDto(statsList.stream()
                    .map(s -> conversionService.convert(s, BaseballPitchingStatsGraphQLDto.class))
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
