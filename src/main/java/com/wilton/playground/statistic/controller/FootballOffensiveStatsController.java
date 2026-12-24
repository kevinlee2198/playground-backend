package com.wilton.playground.statistic.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.controller.dto.FootballOffensiveStatsFilterInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.FootballOffensiveStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.FootballOffensiveStatsSortInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveFootballOffensiveStatsResponseGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveStatsInputGraphQLDto;
import com.wilton.playground.statistic.domain.football.FootballOffensiveStats;
import com.wilton.playground.statistic.service.FootballOffensiveStatsService;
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
class FootballOffensiveStatsController extends AbstractStatisticController {
    private final FootballOffensiveStatsService footballOffensiveStatsService;

    @Autowired
    FootballOffensiveStatsController(
            FootballOffensiveStatsService footballOffensiveStatsService,
            PlaygroundUserRepository playgroundUserRepository,
            GameService gameService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            ConversionService conversionService,
            HiddenUsers hiddenUsers) {
        super(playgroundUserRepository, gameService, gameGraphQLDtoFactory, conversionService, hiddenUsers);
        this.footballOffensiveStatsService = footballOffensiveStatsService;
    }

    @QueryMapping
    public Window<FootballOffensiveStatsGraphQLDto> footballOffensiveStats(
            @Argument @Valid FootballOffensiveStatsFilterInputGraphQLDto input,
            @Argument List<FootballOffensiveStatsSortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        requireGameOrUserIds(input.gameIds(), input.userIds());

        Sort sortObj = buildSort(sort);
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Set<Long> linkGrantedGameIds = linkGrants(input.shareTokens());

        Window<FootballOffensiveStats> stats = footballOffensiveStatsService.getStats(
                input.gameIds(),
                input.userIds(),
                new Scrollable(position, limit, sortObj),
                principal,
                blockedUserContext,
                linkGrantedGameIds);
        return markLinkGranted(
                stats.map(s -> conversionService.convert(s, FootballOffensiveStatsGraphQLDto.class)),
                linkGrantedGameIds);
    }

    @BatchMapping(typeName = "FootballOffensiveStats", field = "user")
    public Map<FootballOffensiveStatsGraphQLDto, Object> user(
            List<FootballOffensiveStatsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapUser(statDtos, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "FootballOffensiveStats", field = "game")
    public Map<FootballOffensiveStatsGraphQLDto, GameGraphQLDto> game(
            List<FootballOffensiveStatsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapGame(statDtos, principal, blockedUserContext);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object saveFootballOffensiveStats(
            @Argument @Valid SaveStatsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return saveStats(
                footballOffensiveStatsService,
                input,
                principal,
                blockedUserContext,
                FootballOffensiveStatsGraphQLDto.class,
                SaveFootballOffensiveStatsResponseGraphQLDto::new);
    }
}
