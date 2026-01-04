package com.wilton.playground.statistic.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.api.SortInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.statistic.controller.dto.AbstractStatisticGraphQLDto;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Sort;

public abstract class AbstractStatisticController {
    protected final PlayerService playerService;
    protected final GameService gameService;
    protected final ConversionService conversionService;

    protected AbstractStatisticController(
            PlayerService playerService, GameService gameService, ConversionService conversionService) {
        this.playerService = playerService;
        this.gameService = gameService;
        this.conversionService = conversionService;
    }

    protected <T extends AbstractStatisticGraphQLDto> Map<T, PlayerGraphQLDto> batchMapPlayer(List<T> scoreDtos) {
        Set<Long> playerIds = scoreDtos.stream().map(T::getPlayerId).collect(Collectors.toSet());

        Map<Long, PlayerGraphQLDto> playerMap = playerService.getPlayers(playerIds).stream()
                .map(p -> conversionService.convert(p, PlayerGraphQLDto.class))
                .collect(Collectors.toMap(PlayerGraphQLDto::getId, Function.identity()));

        return scoreDtos.stream()
                .collect(Collectors.toMap(
                        Function.identity(), // Key must be the exact DTO instance from the list
                        dto -> playerMap.get(dto.getPlayerId())));
    }

    protected <T extends AbstractStatisticGraphQLDto> Map<T, GameGraphQLDto> batchMapGame(List<T> scoreDtos) {
        Set<Long> gameIds = scoreDtos.stream().map(T::getGameId).collect(Collectors.toSet());

        Map<Long, GameGraphQLDto> gameMap = gameService.getGames(gameIds).stream()
                .map(g -> conversionService.convert(g, GameGraphQLDto.class))
                .collect(Collectors.toMap(GameGraphQLDto::getId, Function.identity()));

        return scoreDtos.stream().collect(Collectors.toMap(Function.identity(), dto -> gameMap.get(dto.getGameId())));
    }

    /**
     * Helper to convert GraphQL input to Spring Data Sort
     */
    protected <T extends SortInputGraphQLDto> Sort buildSort(List<T> sortInputs) {
        Sort primarySort = GraphQLScrollUtil.buildSort(sortInputs);

        // ALWAYS add a tie-breaker (Player ID + Game ID)
        // If you don't do this, pagination will skip rows if multiple players have the same points.
        return primarySort.and(Sort.by("game.id", "player.id"));
    }
}
