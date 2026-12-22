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
import com.wilton.playground.statistic.controller.dto.FootballDefensiveStatsFilterInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.FootballDefensiveStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.FootballDefensiveStatsSortInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveFootballDefensiveStatsBulkInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveFootballDefensiveStatsBulkResponseGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveFootballDefensiveStatsInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveFootballDefensiveStatsResponseGraphQLDto;
import com.wilton.playground.statistic.domain.football.FootballDefensiveStats;
import com.wilton.playground.statistic.exception.InvalidSportTypeException;
import com.wilton.playground.statistic.service.FootballDefensiveStatsService;
import com.wilton.playground.statistic.service.dto.FootballDefensiveStatsSaveRequest;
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
public class FootballDefensiveStatsController extends AbstractStatisticController {
    private final FootballDefensiveStatsService footballDefensiveStatsService;

    @Autowired
    public FootballDefensiveStatsController(
            FootballDefensiveStatsService footballDefensiveStatsService,
            PlaygroundUserRepository playgroundUserRepository,
            GameService gameService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            ConversionService conversionService,
            HiddenUsers hiddenUsers) {
        super(playgroundUserRepository, gameService, gameGraphQLDtoFactory, conversionService, hiddenUsers);
        this.footballDefensiveStatsService = footballDefensiveStatsService;
    }

    @QueryMapping
    public Window<FootballDefensiveStatsGraphQLDto> footballDefensiveStats(
            @Argument @Valid FootballDefensiveStatsFilterInputGraphQLDto input,
            @Argument List<FootballDefensiveStatsSortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        requireGameOrUserIds(input.gameIds(), input.userIds());

        Sort sortObj = buildSort(sort);
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Set<Long> linkGrantedGameIds = linkGrants(input.shareTokens());

        Window<FootballDefensiveStats> stats = footballDefensiveStatsService.getStats(
                input.gameIds(),
                input.userIds(),
                new Scrollable(position, limit, sortObj),
                principal,
                blockedUserContext,
                linkGrantedGameIds);
        return markLinkGranted(
                stats.map(s -> conversionService.convert(s, FootballDefensiveStatsGraphQLDto.class)),
                linkGrantedGameIds);
    }

    @BatchMapping(typeName = "FootballDefensiveStats", field = "user")
    public Map<FootballDefensiveStatsGraphQLDto, Object> user(
            List<FootballDefensiveStatsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapUser(statDtos, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "FootballDefensiveStats", field = "game")
    public Map<FootballDefensiveStatsGraphQLDto, GameGraphQLDto> game(
            List<FootballDefensiveStatsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapGame(statDtos, principal, blockedUserContext);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object saveFootballDefensiveStats(
            @Argument SaveFootballDefensiveStatsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        try {
            FootballDefensiveStatsSaveRequest request =
                    conversionService.convert(input, FootballDefensiveStatsSaveRequest.class);
            FootballDefensiveStats stats =
                    footballDefensiveStatsService.saveStats(request, principal, blockedUserContext);
            return new SaveFootballDefensiveStatsResponseGraphQLDto(
                    conversionService.convert(stats, FootballDefensiveStatsGraphQLDto.class));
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
    public Object saveFootballDefensiveStatsBulk(
            @Argument SaveFootballDefensiveStatsBulkInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        try {
            Long gameId = input.gameId();
            List<FootballDefensiveStatsSaveRequest> saveRequests = input.defensiveStats().stream()
                    .map(dto -> conversionService.convert(dto, FootballDefensiveStatsSaveRequest.class))
                    .peek(req -> req.setGameId(gameId))
                    .toList();
            List<FootballDefensiveStats> statsList =
                    footballDefensiveStatsService.saveStatsBulk(saveRequests, principal, blockedUserContext);
            return new SaveFootballDefensiveStatsBulkResponseGraphQLDto(statsList.stream()
                    .map(s -> conversionService.convert(s, FootballDefensiveStatsGraphQLDto.class))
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
