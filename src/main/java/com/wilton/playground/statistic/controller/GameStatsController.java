package com.wilton.playground.statistic.controller;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.shared.PlayerStats;
import com.wilton.playground.common.shared.StatCategory;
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
import com.wilton.playground.statistic.controller.dto.TennisStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.VolleyballStatsGraphQLDto;
import com.wilton.playground.user.controller.dto.HiddenUsers;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class GameStatsController {

    static final Map<StatCategory, Class<? extends AbstractStatisticGraphQLDto>> ROW_TYPES = Map.of(
            StatCategory.BASKETBALL, BasketballStatsGraphQLDto.class,
            StatCategory.PICKLEBALL, PickleballStatsGraphQLDto.class,
            StatCategory.TENNIS, TennisStatsGraphQLDto.class,
            StatCategory.VOLLEYBALL, VolleyballStatsGraphQLDto.class,
            StatCategory.BASEBALL_BATTING, BaseballBattingStatsGraphQLDto.class,
            StatCategory.BASEBALL_PITCHING, BaseballPitchingStatsGraphQLDto.class,
            StatCategory.BASEBALL_FIELDING, BaseballFieldingStatsGraphQLDto.class,
            StatCategory.FOOTBALL_OFFENSIVE, FootballOffensiveStatsGraphQLDto.class,
            StatCategory.FOOTBALL_DEFENSIVE, FootballDefensiveStatsGraphQLDto.class,
            StatCategory.FOOTBALL_SPECIAL_TEAMS, FootballSpecialTeamsStatsGraphQLDto.class);

    private final ConversionService conversionService;

    @Autowired
    GameStatsController(ConversionService conversionService) {
        this.conversionService = conversionService;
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
                .filter(row -> !HiddenUsers.hides(row.getUserId(), blockedUserContext))
                .<AbstractStatisticGraphQLDto>map(row -> conversionService.convert(row, ROW_TYPES.get(category)))
                .toList();
    }
}
