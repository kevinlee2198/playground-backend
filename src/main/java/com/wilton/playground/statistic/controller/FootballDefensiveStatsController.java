package com.wilton.playground.statistic.controller;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.controller.dto.FootballDefensiveStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.FootballDefensiveStatsSortInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveFootballDefensiveStatsResponseGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveStatsInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.StatsFilterInputGraphQLDto;
import com.wilton.playground.statistic.service.StatisticService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class FootballDefensiveStatsController extends AbstractStatisticController<FootballDefensiveStatsGraphQLDto> {

    @Autowired
    FootballDefensiveStatsController(
            StatisticService statisticService, GameService gameService, ConversionService conversionService) {
        super(
                StatCategory.FOOTBALL_DEFENSIVE,
                FootballDefensiveStatsGraphQLDto.class,
                statisticService,
                gameService,
                conversionService);
    }

    @QueryMapping
    public Window<FootballDefensiveStatsGraphQLDto> footballDefensiveStats(
            @Argument @Valid StatsFilterInputGraphQLDto input,
            @Argument List<FootballDefensiveStatsSortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return readStats(input, sort, subrange, principal, blockedUserContext);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object saveFootballDefensiveStats(
            @Argument @Valid SaveStatsInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return saveStats(input, principal, SaveFootballDefensiveStatsResponseGraphQLDto::new);
    }
}
