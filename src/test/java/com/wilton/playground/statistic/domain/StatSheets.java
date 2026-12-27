package com.wilton.playground.statistic.domain;

import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.statistic.domain.baseball.BaseballBattingStats;
import com.wilton.playground.statistic.domain.baseball.BaseballFieldingStats;
import com.wilton.playground.statistic.domain.baseball.BaseballPitchingStats;
import com.wilton.playground.statistic.domain.basketball.BasketballStats;
import com.wilton.playground.statistic.domain.football.FootballDefensiveStats;
import com.wilton.playground.statistic.domain.football.FootballOffensiveStats;
import com.wilton.playground.statistic.domain.football.FootballSpecialTeamsStats;
import com.wilton.playground.statistic.domain.pickleball.PickleballStats;
import com.wilton.playground.statistic.domain.soccer.SoccerStats;
import com.wilton.playground.statistic.domain.tennis.TennisStats;
import com.wilton.playground.statistic.domain.volleyball.VolleyballStats;
import jakarta.persistence.Table;

public final class StatSheets {

    private StatSheets() {}

    public static StatSheet<? extends AbstractStatistic> of(StatCategory category) {
        return switch (category) {
            case BASKETBALL -> BasketballStats.SHEET;
            case PICKLEBALL -> PickleballStats.SHEET;
            case TENNIS -> TennisStats.SHEET;
            case VOLLEYBALL -> VolleyballStats.SHEET;
            case SOCCER -> SoccerStats.SHEET;
            case BASEBALL_BATTING -> BaseballBattingStats.SHEET;
            case BASEBALL_PITCHING -> BaseballPitchingStats.SHEET;
            case BASEBALL_FIELDING -> BaseballFieldingStats.SHEET;
            case FOOTBALL_OFFENSIVE -> FootballOffensiveStats.SHEET;
            case FOOTBALL_DEFENSIVE -> FootballDefensiveStats.SHEET;
            case FOOTBALL_SPECIAL_TEAMS -> FootballSpecialTeamsStats.SHEET;
        };
    }

    public static Class<? extends AbstractStatistic> entityOf(StatCategory category) {
        return of(category).newRow().get().getClass();
    }

    public static String tableOf(StatCategory category) {
        return entityOf(category).getAnnotation(Table.class).name();
    }
}
