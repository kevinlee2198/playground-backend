package com.wilton.playground.statistic.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.event.BasketballStatsSavedEventGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.controller.dto.BasketballStatsFilterInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.BasketballStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.BasketballStatsSortInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveBasketballStatsResponseGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveStatsInputGraphQLDto;
import com.wilton.playground.statistic.domain.basketball.BasketballStats;
import com.wilton.playground.statistic.service.BasketballStatsService;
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
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class BasketballStatsController extends AbstractStatisticController {
    private final BasketballStatsService basketballStatsService;

    @Autowired
    BasketballStatsController(
            BasketballStatsService basketballStatsService,
            PlaygroundUserRepository playgroundUserRepository,
            GameService gameService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            ConversionService conversionService,
            HiddenUsers hiddenUsers) {
        super(playgroundUserRepository, gameService, gameGraphQLDtoFactory, conversionService, hiddenUsers);
        this.basketballStatsService = basketballStatsService;
    }

    @QueryMapping
    public Window<BasketballStatsGraphQLDto> basketballStats(
            @Argument @Valid BasketballStatsFilterInputGraphQLDto input,
            @Argument List<BasketballStatsSortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        requireGameOrUserIds(input.gameIds(), input.userIds());

        Sort sortObj = buildSort(sort);
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Set<Long> linkGrantedGameIds = linkGrants(input.shareTokens());

        Window<BasketballStats> stats = basketballStatsService.getStats(
                input.gameIds(),
                input.userIds(),
                new Scrollable(position, limit, sortObj),
                principal,
                blockedUserContext,
                linkGrantedGameIds);
        return markLinkGranted(
                stats.map(stat -> conversionService.convert(stat, BasketballStatsGraphQLDto.class)),
                linkGrantedGameIds);
    }

    @BatchMapping(typeName = "BasketballStats", field = "user")
    public Map<BasketballStatsGraphQLDto, Object> user(
            List<BasketballStatsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapUser(statDtos, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "BasketballStats", field = "game")
    public Map<BasketballStatsGraphQLDto, GameGraphQLDto> game(
            List<BasketballStatsGraphQLDto> statDtos,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return super.batchMapGame(statDtos, principal, blockedUserContext);
    }

    @SchemaMapping(typeName = "BasketballStatsSavedEvent", field = "basketballStats")
    public List<BasketballStatsGraphQLDto> basketballStatsForSavedEvent(
            BasketballStatsSavedEventGraphQLDto event,
            @ContextValue PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return basketballStatsService.getStatsByIds(event.statisticIds(), principal, blockedUserContext).stream()
                .map(stat -> conversionService.convert(stat, BasketballStatsGraphQLDto.class))
                .toList();
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object saveBasketballStats(
            @Argument @Valid SaveStatsInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return saveStats(
                basketballStatsService,
                input,
                principal,
                blockedUserContext,
                BasketballStatsGraphQLDto.class,
                SaveBasketballStatsResponseGraphQLDto::new);
    }
}
