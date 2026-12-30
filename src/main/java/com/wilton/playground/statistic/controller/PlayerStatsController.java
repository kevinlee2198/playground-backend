package com.wilton.playground.statistic.controller;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.controller.dto.AbstractStatisticGraphQLDto;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.web.bind.annotation.RestController;

@RestController
class PlayerStatsController {

    private final GameService gameService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @Autowired
    PlayerStatsController(GameService gameService, GameGraphQLDtoFactory gameGraphQLDtoFactory) {
        this.gameService = gameService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
    }

    @BatchMapping(typeName = "PlayerStats", field = "game")
    public Map<AbstractStatisticGraphQLDto, GameGraphQLDto> game(
            List<AbstractStatisticGraphQLDto> rows, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<Long, List<AbstractStatisticGraphQLDto>> rowsByGameId =
                rows.stream().collect(Collectors.groupingBy(AbstractStatisticGraphQLDto::getGameId));
        Set<Long> linkGrantedGameIds = rows.stream()
                .filter(AbstractStatisticGraphQLDto::isLinkGranted)
                .map(AbstractStatisticGraphQLDto::getGameId)
                .collect(Collectors.toSet());

        Map<AbstractStatisticGraphQLDto, GameGraphQLDto> gameByRow = new HashMap<>();
        Scrollable scrollable = Scrollable.unbounded();
        boolean hasNext;
        do {
            Window<Game> window =
                    gameService.getGames(rowsByGameId.keySet(), scrollable, principal, linkGrantedGameIds);
            gameGraphQLDtoFactory.createMap(window.getContent()).forEach((gameId, game) -> {
                game.setLinkAuthorized(linkGrantedGameIds.contains(gameId));
                rowsByGameId.get(gameId).forEach(row -> gameByRow.put(row, game));
            });
            hasNext = window.hasNext();
            if (hasNext) {
                scrollable = scrollable.withPosition(window.positionAt(window.size() - 1));
            }
        } while (hasNext);
        return gameByRow;
    }
}
