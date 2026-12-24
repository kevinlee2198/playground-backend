package com.wilton.playground.statistic.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.api.SortInputGraphQLDto;
import com.wilton.playground.common.controller.dto.error.InputViolationsError;
import com.wilton.playground.common.controller.dto.error.NotAllowedError;
import com.wilton.playground.common.controller.dto.error.NotAllowedReason;
import com.wilton.playground.common.controller.dto.error.NotFoundError;
import com.wilton.playground.common.controller.dto.error.NotFoundSubject;
import com.wilton.playground.common.controller.dto.error.ReadOnlyError;
import com.wilton.playground.common.controller.dto.error.ReadOnlySubject;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.InputViolationsException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.controller.dto.AbstractStatisticGraphQLDto;
import com.wilton.playground.statistic.controller.dto.RefusedStatChangeGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveStatsInputGraphQLDto;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.service.StatisticService;
import com.wilton.playground.statistic.service.dto.StatsSaveRequest;
import com.wilton.playground.statistic.service.dto.StatsSaveResult;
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
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.util.CollectionUtils;

abstract class AbstractStatisticController {
    protected final PlaygroundUserRepository playgroundUserRepository;
    protected final GameService gameService;
    protected final GameGraphQLDtoFactory gameGraphQLDtoFactory;
    protected final ConversionService conversionService;
    private final HiddenUsers hiddenUsers;

    protected AbstractStatisticController(
            PlaygroundUserRepository playgroundUserRepository,
            GameService gameService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            ConversionService conversionService,
            HiddenUsers hiddenUsers) {
        this.playgroundUserRepository = playgroundUserRepository;
        this.gameService = gameService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
        this.conversionService = conversionService;
        this.hiddenUsers = hiddenUsers;
    }

    protected void requireGameOrUserIds(Set<Long> gameIds, Set<Long> userIds) {
        if (CollectionUtils.isEmpty(gameIds) && CollectionUtils.isEmpty(userIds)) {
            throw new IllegalArgumentException("At least one of gameIds or userIds must be provided");
        }
    }

    protected <T extends AbstractStatistic, D extends AbstractStatisticGraphQLDto> Object saveStats(
            StatisticService<T> service,
            SaveStatsInputGraphQLDto input,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext,
            Class<D> rowType,
            BiFunction<List<D>, List<RefusedStatChangeGraphQLDto>, Object> response) {
        StatsSaveRequest request = conversionService.convert(input, StatsSaveRequest.class);
        StatsSaveResult<T> result;
        try {
            result = service.saveStats(request, principal, blockedUserContext);
        } catch (InputViolationsException e) {
            return new InputViolationsError(e.getViolations());
        } catch (ResourceNotFoundException e) {
            return new NotFoundError(NotFoundSubject.GAME, List.of(input.gameId()));
        } catch (AccessDeniedException e) {
            return new NotAllowedError(NotAllowedReason.ROLE_REQUIRED);
        } catch (GameReadOnlyException e) {
            return new ReadOnlyError(ReadOnlySubject.GAME);
        }
        return response.apply(
                result.rows().stream()
                        .map(row -> conversionService.convert(row, rowType))
                        .toList(),
                result.refused().stream()
                        .map(refused -> new RefusedStatChangeGraphQLDto(refused.userId(), refused.field()))
                        .toList());
    }

    protected Set<Long> linkGrants(Collection<String> tokens) {
        return tokens == null || tokens.isEmpty() ? Set.of() : gameService.findLinkedGameIds(tokens);
    }

    protected <T extends AbstractStatisticGraphQLDto> Window<T> markLinkGranted(
            Window<T> statDtos, Set<Long> linkGrantedGameIds) {
        statDtos.forEach(dto -> dto.setLinkGranted(linkGrantedGameIds.contains(dto.getGameId())));
        return statDtos;
    }

    protected <T extends AbstractStatisticGraphQLDto> Map<T, Object> batchMapUser(
            List<T> scoreDtos, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        Set<Long> userIds = scoreDtos.stream().map(T::getUserId).collect(Collectors.toSet());

        Scrollable scrollable = Scrollable.unbounded();

        Map<T, Object> response = new HashMap<>();
        Map<Long, List<T>> userIdToScoreDto = new HashMap<>();
        for (T dto : scoreDtos) {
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
                List<T> dtos = userIdToScoreDto.get(user.getId());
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

    protected <T extends AbstractStatisticGraphQLDto> Map<T, GameGraphQLDto> batchMapGame(
            List<T> scoreDtos, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        Set<Long> gameIds = scoreDtos.stream().map(T::getGameId).collect(Collectors.toSet());
        Set<Long> linkGrantedGameIds =
                scoreDtos.stream().filter(T::isLinkGranted).map(T::getGameId).collect(Collectors.toSet());

        Scrollable scrollable = Scrollable.unbounded();

        Map<T, GameGraphQLDto> response = new HashMap<>();
        Map<Long, List<T>> gameIdToScoreDto = new HashMap<>();
        for (T dto : scoreDtos) {
            gameIdToScoreDto
                    .computeIfAbsent(dto.getGameId(), ignored -> new ArrayList<>())
                    .add(dto);
        }

        boolean hasNext;
        do {
            Window<Game> window =
                    gameService.getGames(gameIds, scrollable, principal, blockedUserContext, linkGrantedGameIds);
            Map<Long, GameGraphQLDto> dtoByGameId = gameGraphQLDtoFactory.createMap(window.getContent());
            for (Map.Entry<Long, GameGraphQLDto> entry : dtoByGameId.entrySet()) {
                entry.getValue().setLinkAuthorized(linkGrantedGameIds.contains(entry.getKey()));
                List<T> dtos = gameIdToScoreDto.get(entry.getKey());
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

    protected <T extends SortInputGraphQLDto> Sort buildSort(List<T> sortInputs) {
        Sort primarySort = GraphQLScrollUtil.buildSort(sortInputs);
        return primarySort.and(Sort.by("game.id", "user.id"));
    }
}
