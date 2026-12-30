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
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AthleteStatsController {

    private final GameService gameService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @Autowired
    AthleteStatsController(GameService gameService, GameGraphQLDtoFactory gameGraphQLDtoFactory) {
        this.gameService = gameService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
    }

    @BatchMapping(typeName = "AthleteStats", field = "game")
    public Map<AbstractStatisticGraphQLDto, GameGraphQLDto> game(
            List<AbstractStatisticGraphQLDto> rows, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<Long, List<AbstractStatisticGraphQLDto>> rowsByGameId =
                rows.stream().collect(Collectors.groupingBy(AbstractStatisticGraphQLDto::getGameId));
        Set<Long> linkGrantedGameIds = rows.stream()
                .filter(AbstractStatisticGraphQLDto::isLinkGranted)
                .map(AbstractStatisticGraphQLDto::getGameId)
                .collect(Collectors.toSet());

        Set<Long> gameIds = rowsByGameId.keySet();
        List<Game> games = gameService
                .getGames(gameIds, Scrollable.ofSize(gameIds.size()), principal, linkGrantedGameIds)
                .getContent();

        Map<AbstractStatisticGraphQLDto, GameGraphQLDto> gameByRow = new HashMap<>();
        gameGraphQLDtoFactory.createMap(games).forEach((gameId, game) -> {
            game.setLinkAuthorized(linkGrantedGameIds.contains(gameId));
            rowsByGameId.get(gameId).forEach(row -> gameByRow.put(row, game));
        });
        return gameByRow;
    }
}
