package com.wilton.playground.statistic.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.api.SortInputGraphQLDto;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.statistic.controller.dto.AbstractStatisticGraphQLDto;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.service.BlockedUserContext;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;

public abstract class AbstractStatisticController {
    protected final PlayerService playerService;
    protected final GameService gameService;
    protected final GameMetadataService gameMetadataService;
    protected final ConversionService conversionService;
    protected final BlockedUserContext blockedUserContext;

    protected AbstractStatisticController(
            PlayerService playerService,
            GameService gameService,
            GameMetadataService gameMetadataService,
            ConversionService conversionService,
            BlockedUserContext blockedUserContext) {
        this.playerService = playerService;
        this.gameService = gameService;
        this.gameMetadataService = gameMetadataService;
        this.conversionService = conversionService;
        this.blockedUserContext = blockedUserContext;
    }

    protected <T extends AbstractStatisticGraphQLDto> Map<T, PlayerGraphQLDto> batchMapPlayer(
            List<T> scoreDtos, PlaygroundPrincipal principal) {
        Set<Long> playerIds = scoreDtos.stream().map(T::getPlayerId).collect(Collectors.toSet());

        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        Map<T, PlayerGraphQLDto> response = new HashMap<>();
        Map<Long, List<T>> playerIdToScoreDto = new HashMap<>();
        for (T dto : scoreDtos) {
            playerIdToScoreDto
                    .computeIfAbsent(dto.getPlayerId(), ignored -> new ArrayList<>())
                    .add(dto);
        }

        boolean hasNext;
        do {
            Window<Player> window =
                    playerService.getPlayers(playerIds, new Scrollable(position, limit, sort), principal);
            for (Player player : window) {
                PlayerGraphQLDto playerGraphQLDto = conversionService.convert(player, PlayerGraphQLDto.class);
                List<T> dtos = playerIdToScoreDto.get(player.getId());
                if (dtos != null) {
                    dtos.forEach(scoreDto -> response.put(scoreDto, playerGraphQLDto));
                }
            }

            hasNext = window.hasNext();
            if (hasNext) {
                position = window.positionAt(window.size() - 1);
            }
        } while (hasNext);

        if (principal != null) {
            response.replaceAll((key, player) -> {
                if (player != null
                        && player.getUserId() != null
                        && blockedUserContext.isBlocked(principal.id(), player.getUserId())) {
                    return player.withFieldsRedacted();
                }
                return player;
            });
        }
        return response;
    }

    protected <T extends AbstractStatisticGraphQLDto> Map<T, GameGraphQLDto> batchMapGame(
            List<T> scoreDtos, PlaygroundPrincipal principal) {
        Set<Long> gameIds = scoreDtos.stream().map(T::getGameId).collect(Collectors.toSet());

        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        Map<T, GameGraphQLDto> response = new HashMap<>();
        Map<Long, List<T>> gameIdToScoreDto = new HashMap<>();
        for (T dto : scoreDtos) {
            gameIdToScoreDto
                    .computeIfAbsent(dto.getGameId(), ignored -> new ArrayList<>())
                    .add(dto);
        }

        boolean hasNext;
        do {
            Window<Game> window = gameService.getGames(gameIds, new Scrollable(position, limit, sort), principal);
            for (Game game : window) {
                GameGraphQLDto playerGraphQLDto = conversionService.convert(game, GameGraphQLDto.class);
                playerGraphQLDto.setSportSubtype(gameMetadataService.getSubtype(game));
                List<T> dtos = gameIdToScoreDto.get(game.getId());
                if (dtos != null) {
                    dtos.forEach(scoreDto -> response.put(scoreDto, playerGraphQLDto));
                }
            }

            hasNext = window.hasNext();
            if (hasNext) {
                position = window.positionAt(window.size() - 1);
            }
        } while (hasNext);

        return response;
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
