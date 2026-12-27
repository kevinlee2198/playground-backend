package com.wilton.playground.statistic.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.api.SortInputGraphQLDto;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.controller.dto.AbstractStatisticGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveStatsInputGraphQLDto;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.service.StatisticService;
import com.wilton.playground.statistic.service.dto.StatsSaveRequest;
import com.wilton.playground.user.controller.dto.HiddenUsers;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.util.CollectionUtils;

abstract class AbstractStatisticController<D extends AbstractStatisticGraphQLDto> {
    private final StatCategory category;
    private final Class<D> rowType;
    private final StatisticService statisticService;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final GameService gameService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;
    private final ConversionService conversionService;
    private final HiddenUsers hiddenUsers;

    protected AbstractStatisticController(
            StatCategory category,
            Class<D> rowType,
            StatisticService statisticService,
            PlaygroundUserRepository playgroundUserRepository,
            GameService gameService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            ConversionService conversionService,
            HiddenUsers hiddenUsers) {
        this.category = category;
        this.rowType = rowType;
        this.statisticService = statisticService;
        this.playgroundUserRepository = playgroundUserRepository;
        this.gameService = gameService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
        this.conversionService = conversionService;
        this.hiddenUsers = hiddenUsers;
    }

    protected Window<D> readStats(
            Set<Long> gameIds,
            Set<Long> userIds,
            Set<String> shareTokens,
            List<? extends SortInputGraphQLDto> sort,
            ScrollSubrange subrange,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        requireGameOrUserIds(gameIds, userIds);

        Scrollable scrollable = new Scrollable(
                GraphQLScrollUtil.defaultKeysetPosition(subrange),
                GraphQLScrollUtil.defaultLimit(subrange),
                GraphQLScrollUtil.buildSort(sort).and(Sort.by("game.id", "user.id")));
        Set<Long> linkGrantedGameIds = linkGrants(shareTokens);

        Window<? extends AbstractStatistic> stats = statisticService.getStats(
                category, gameIds, userIds, scrollable, principal, blockedUserContext, linkGrantedGameIds);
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
        return tokens == null || tokens.isEmpty() ? Set.of() : gameService.findLinkedGameIds(tokens);
    }

    protected Object saveStats(
            SaveStatsInputGraphQLDto input,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext,
            Function<List<D>, Object> response) {
        StatsSaveRequest request = conversionService.convert(input, StatsSaveRequest.class);
        List<? extends AbstractStatistic> saved =
                statisticService.saveStats(category, request, principal, blockedUserContext);
        return response.apply(saved.stream()
                .map(row -> conversionService.convert(row, rowType))
                .toList());
    }

    protected Map<D, Object> batchMapUser(
            List<D> scoreDtos, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        Set<Long> userIds = scoreDtos.stream().map(D::getUserId).collect(Collectors.toSet());

        Scrollable scrollable = Scrollable.unbounded();

        Map<D, Object> response = new HashMap<>();
        Map<Long, List<D>> userIdToScoreDto = new HashMap<>();
        for (D dto : scoreDtos) {
            userIdToScoreDto
                    .computeIfAbsent(dto.getUserId(), ignored -> new ArrayList<>())
                    .add(dto);
        }

        boolean hasNext;
        do {
            Window<PlaygroundUser> window = playgroundUserRepository.findByIdIn(
                    userIds, scrollable.position(), scrollable.limit(), scrollable.sort());
            for (PlaygroundUser user : window) {
                UserGraphQLDto userGraphQLDto = conversionService.convert(user, UserGraphQLDto.class);
                List<D> dtos = userIdToScoreDto.get(user.getId());
                if (dtos != null) {
                    dtos.forEach(scoreDto -> response.put(
                            scoreDto,
                            hiddenUsers.onGame(userGraphQLDto, scoreDto.getGameId(), principal, blockedUserContext)));
                }
            }

            hasNext = window.hasNext();
            if (hasNext) {
                scrollable = scrollable.withPosition(window.positionAt(window.size() - 1));
            }
        } while (hasNext);

        return response;
    }

    protected Map<D, GameGraphQLDto> batchMapGame(List<D> scoreDtos, PlaygroundPrincipal principal) {
        Set<Long> gameIds = scoreDtos.stream().map(D::getGameId).collect(Collectors.toSet());
        Set<Long> linkGrantedGameIds =
                scoreDtos.stream().filter(D::isLinkGranted).map(D::getGameId).collect(Collectors.toSet());

        Scrollable scrollable = Scrollable.unbounded();

        Map<D, GameGraphQLDto> response = new HashMap<>();
        Map<Long, List<D>> gameIdToScoreDto = new HashMap<>();
        for (D dto : scoreDtos) {
            gameIdToScoreDto
                    .computeIfAbsent(dto.getGameId(), ignored -> new ArrayList<>())
                    .add(dto);
        }

        boolean hasNext;
        do {
            Window<Game> window = gameService.getGames(gameIds, scrollable, principal, linkGrantedGameIds);
            Map<Long, GameGraphQLDto> dtoByGameId = gameGraphQLDtoFactory.createMap(window.getContent());
            for (Map.Entry<Long, GameGraphQLDto> entry : dtoByGameId.entrySet()) {
                entry.getValue().setLinkAuthorized(linkGrantedGameIds.contains(entry.getKey()));
                List<D> dtos = gameIdToScoreDto.get(entry.getKey());
                if (dtos != null) {
                    dtos.forEach(scoreDto -> response.put(scoreDto, entry.getValue()));
                }
            }

            hasNext = window.hasNext();
            if (hasNext) {
                scrollable = scrollable.withPosition(window.positionAt(window.size() - 1));
            }
        } while (hasNext);

        return response;
    }
}
