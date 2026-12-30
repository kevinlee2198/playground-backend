package com.wilton.playground.statistic.controller;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.shared.PlayerStats;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameStatsChangedEventGraphQLDto;
import com.wilton.playground.statistic.controller.dto.AbstractStatisticGraphQLDto;
import com.wilton.playground.statistic.controller.dto.BaseballBattingStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.BaseballFieldingStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.BaseballPitchingStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.BasketballStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.FootballDefensiveStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.FootballOffensiveStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.FootballSpecialTeamsStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.PickleballStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SoccerStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.TennisStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.VolleyballStatsGraphQLDto;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.service.GameStatsService;
import com.wilton.playground.user.service.PersonDisplay;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class GameStatsController {

    private final GameStatsService gameStatsService;
    private final ConversionService conversionService;

    @Autowired
    GameStatsController(GameStatsService gameStatsService, ConversionService conversionService) {
        this.gameStatsService = gameStatsService;
        this.conversionService = conversionService;
    }

    @BatchMapping(typeName = "Game", field = "stats")
    public Map<GameGraphQLDto, Map<String, List<AbstractStatisticGraphQLDto>>> stats(
            List<GameGraphQLDto> games, @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Map<GameGraphQLDto, Map<String, List<AbstractStatisticGraphQLDto>>> stats = new HashMap<>();
        games.forEach(game -> stats.put(game, new HashMap<>()));
        games.stream()
                .collect(Collectors.groupingBy(GameGraphQLDto::getSportType))
                .forEach((sportType, gamesOfSport) -> {
                    Set<Long> gameIds =
                            gamesOfSport.stream().map(GameGraphQLDto::getId).collect(Collectors.toSet());
                    for (StatCategory category : StatCategory.of(sportType)) {
                        Map<Long, List<AbstractStatistic>> rowsByGameId =
                                gameStatsService.rowsOf(category, gameIds).stream()
                                        .collect(Collectors.groupingBy(row ->
                                                row.getAthlete().getGame().getId()));
                        for (GameGraphQLDto game : gamesOfSport) {
                            List<AbstractStatisticGraphQLDto> rows = visibleRows(
                                    category, rowsByGameId.getOrDefault(game.getId(), List.of()), blockedUserContext);
                            rows.forEach(row -> row.setLinkGranted(game.isLinkAuthorized()));
                            stats.get(game).put(category.fieldName(), rows);
                        }
                    }
                });
        return stats;
    }

    @SchemaMapping(typeName = "GameStatsChangedEvent", field = "stats")
    public Map<String, List<AbstractStatisticGraphQLDto>> changedStats(
            GameStatsChangedEventGraphQLDto event,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return Map.of(event.category().fieldName(), visibleRows(event.category(), event.rows(), blockedUserContext));
    }

    private List<AbstractStatisticGraphQLDto> visibleRows(
            StatCategory category, List<? extends PlayerStats> rows, BlockedUserContext blockedUserContext) {
        return rows.stream()
                .filter(row -> !PersonDisplay.hides(row.getUserId(), blockedUserContext))
                .<AbstractStatisticGraphQLDto>map(row -> conversionService.convert(row, rowType(category)))
                .toList();
    }

    static Class<? extends AbstractStatisticGraphQLDto> rowType(StatCategory category) {
        return switch (category) {
            case BASKETBALL -> BasketballStatsGraphQLDto.class;
            case PICKLEBALL -> PickleballStatsGraphQLDto.class;
            case TENNIS -> TennisStatsGraphQLDto.class;
            case VOLLEYBALL -> VolleyballStatsGraphQLDto.class;
            case SOCCER -> SoccerStatsGraphQLDto.class;
            case BASEBALL_BATTING -> BaseballBattingStatsGraphQLDto.class;
            case BASEBALL_PITCHING -> BaseballPitchingStatsGraphQLDto.class;
            case BASEBALL_FIELDING -> BaseballFieldingStatsGraphQLDto.class;
            case FOOTBALL_OFFENSIVE -> FootballOffensiveStatsGraphQLDto.class;
            case FOOTBALL_DEFENSIVE -> FootballDefensiveStatsGraphQLDto.class;
            case FOOTBALL_SPECIAL_TEAMS -> FootballSpecialTeamsStatsGraphQLDto.class;
        };
    }
}
