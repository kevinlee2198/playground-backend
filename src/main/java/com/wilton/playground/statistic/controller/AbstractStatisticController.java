package com.wilton.playground.statistic.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.api.SortInputGraphQLDto;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.statistic.controller.dto.AbstractStatisticGraphQLDto;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;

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

        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        Map<Long, Player> playerMap = new HashMap<>();

        boolean hasNext;
        do {
            Window<Player> window = playerService.getPlayers(playerIds, new Scrollable(position, limit, sort));
            hasNext = window.hasNext();
            if (hasNext) {
                position = window.positionAt(window.size() - 1);
            }
            window.stream().forEach(player -> playerMap.put(player.getId(), player));
        } while (hasNext);

        return scoreDtos.stream()
                .collect(Collectors.toMap(
                        Function.identity(), // Key must be the exact DTO instance from the list
                        dto -> conversionService.convert(playerMap.get(dto.getPlayerId()), PlayerGraphQLDto.class)));
    }

    protected <T extends AbstractStatisticGraphQLDto> Map<T, GameGraphQLDto> batchMapGame(List<T> scoreDtos) {
        Set<Long> gameIds = scoreDtos.stream().map(T::getGameId).collect(Collectors.toSet());

        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        Map<Long, Game> gameMap = new HashMap<>();

        boolean hasNext;
        do {
            Window<Game> window = gameService.getGames(gameIds, new Scrollable(position, limit, sort));
            hasNext = window.hasNext();
            if (hasNext) {
                position = window.positionAt(window.size() - 1);
            }
            window.stream().forEach(game -> gameMap.put(game.getId(), game));
        } while (hasNext);

        return scoreDtos.stream()
                .collect(Collectors.toMap(
                        Function.identity(),
                        dto -> conversionService.convert(gameMap.get(dto.getGameId()), GameGraphQLDto.class)));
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
