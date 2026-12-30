package com.wilton.playground.statistic.controller;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.controller.dto.BaseballFieldingStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.BaseballFieldingStatsSortInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveBaseballFieldingStatsResponseGraphQLDto;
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
class BaseballFieldingStatsController extends AbstractStatisticController<BaseballFieldingStatsGraphQLDto> {

    @Autowired
    BaseballFieldingStatsController(
            StatisticService statisticService, GameService gameService, ConversionService conversionService) {
        super(
                StatCategory.BASEBALL_FIELDING,
                BaseballFieldingStatsGraphQLDto.class,
                statisticService,
                gameService,
                conversionService);
    }

    @QueryMapping
    public Window<BaseballFieldingStatsGraphQLDto> baseballFieldingStats(
            @Argument @Valid StatsFilterInputGraphQLDto input,
            @Argument List<BaseballFieldingStatsSortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return readStats(input, sort, subrange, principal, blockedUserContext);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object saveBaseballFieldingStats(
            @Argument @Valid SaveStatsInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return saveStats(input, principal, SaveBaseballFieldingStatsResponseGraphQLDto::new);
    }
}
