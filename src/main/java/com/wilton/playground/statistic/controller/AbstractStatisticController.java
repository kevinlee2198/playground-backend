package com.wilton.playground.statistic.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.api.SortInputGraphQLDto;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.controller.dto.AbstractStatisticGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveStatsInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.StatsFilterInputGraphQLDto;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.service.StatisticService;
import com.wilton.playground.statistic.service.dto.StatsSaveRequest;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.util.CollectionUtils;

abstract class AbstractStatisticController<D extends AbstractStatisticGraphQLDto> {
    private final StatCategory category;
    private final Class<D> rowType;
    private final StatisticService statisticService;
    private final GameService gameService;
    private final ConversionService conversionService;

    protected AbstractStatisticController(
            StatCategory category,
            Class<D> rowType,
            StatisticService statisticService,
            GameService gameService,
            ConversionService conversionService) {
        this.category = category;
        this.rowType = rowType;
        this.statisticService = statisticService;
        this.gameService = gameService;
        this.conversionService = conversionService;
    }

    protected Window<D> readStats(
            StatsFilterInputGraphQLDto input,
            List<? extends SortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        requireGameOrUserIds(input.gameIds(), input.userIds());

        Scrollable scrollable = new Scrollable(
                GraphQLScrollUtil.defaultKeysetPosition(subrange),
                GraphQLScrollUtil.defaultLimit(subrange),
                GraphQLScrollUtil.buildSort(sort).and(Sort.by("athlete.id")));
        Set<Long> linkGrantedGameIds = linkGrants(input.shareTokens());

        Window<? extends AbstractStatistic> stats = statisticService.getStats(
                category,
                input.gameIds(),
                input.userIds(),
                scrollable,
                principal,
                blockedUserContext,
                linkGrantedGameIds);
        Window<D> rows = stats.map(stat -> conversionService.convert(stat, rowType));
        rows.forEach(row -> row.setLinkGranted(linkGrantedGameIds.contains(row.getGameId())));
        return rows;
    }

    private void requireGameOrUserIds(Set<Long> gameIds, Set<Long> userIds) {
        if (CollectionUtils.isEmpty(gameIds) && CollectionUtils.isEmpty(userIds)) {
            throw new IllegalArgumentException("At least one of gameIds or userIds must be provided");
        }
    }

    private Set<Long> linkGrants(Collection<String> tokens) {
        return CollectionUtils.isEmpty(tokens) ? Set.of() : gameService.findLinkedGameIds(tokens);
    }

    protected Object saveStats(
            SaveStatsInputGraphQLDto input, PlaygroundPrincipal principal, Function<List<D>, Object> response) {
        StatsSaveRequest request = conversionService.convert(input, StatsSaveRequest.class);
        List<? extends AbstractStatistic> saved = statisticService.saveStats(category, request, principal);
        return response.apply(saved.stream()
                .map(row -> conversionService.convert(row, rowType))
                .toList());
    }
}
