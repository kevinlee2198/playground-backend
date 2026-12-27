package com.wilton.playground.statistic.service.impl;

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
import com.wilton.playground.statistic.repository.BaseballBattingStatsRepository;
import com.wilton.playground.statistic.repository.BaseballFieldingStatsRepository;
import com.wilton.playground.statistic.repository.BaseballPitchingStatsRepository;
import com.wilton.playground.statistic.repository.BasketballStatsRepository;
import com.wilton.playground.statistic.repository.FootballDefensiveStatsRepository;
import com.wilton.playground.statistic.repository.FootballOffensiveStatsRepository;
import com.wilton.playground.statistic.repository.FootballSpecialTeamsStatsRepository;
import com.wilton.playground.statistic.repository.PickleballStatsRepository;
import com.wilton.playground.statistic.repository.SoccerStatsRepository;
import com.wilton.playground.statistic.repository.TennisStatsRepository;
import com.wilton.playground.statistic.repository.VolleyballStatsRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class StatisticCategories {

    private final BasketballStatsRepository basketball;
    private final PickleballStatsRepository pickleball;
    private final TennisStatsRepository tennis;
    private final VolleyballStatsRepository volleyball;
    private final SoccerStatsRepository soccer;
    private final BaseballBattingStatsRepository baseballBatting;
    private final BaseballPitchingStatsRepository baseballPitching;
    private final BaseballFieldingStatsRepository baseballFielding;
    private final FootballOffensiveStatsRepository footballOffensive;
    private final FootballDefensiveStatsRepository footballDefensive;
    private final FootballSpecialTeamsStatsRepository footballSpecialTeams;

    @Autowired
    StatisticCategories(
            BasketballStatsRepository basketball,
            PickleballStatsRepository pickleball,
            TennisStatsRepository tennis,
            VolleyballStatsRepository volleyball,
            SoccerStatsRepository soccer,
            BaseballBattingStatsRepository baseballBatting,
            BaseballPitchingStatsRepository baseballPitching,
            BaseballFieldingStatsRepository baseballFielding,
            FootballOffensiveStatsRepository footballOffensive,
            FootballDefensiveStatsRepository footballDefensive,
            FootballSpecialTeamsStatsRepository footballSpecialTeams) {
        this.basketball = basketball;
        this.pickleball = pickleball;
        this.tennis = tennis;
        this.volleyball = volleyball;
        this.soccer = soccer;
        this.baseballBatting = baseballBatting;
        this.baseballPitching = baseballPitching;
        this.baseballFielding = baseballFielding;
        this.footballOffensive = footballOffensive;
        this.footballDefensive = footballDefensive;
        this.footballSpecialTeams = footballSpecialTeams;
    }

    StatisticCategory<?> of(StatCategory category) {
        return switch (category) {
            case BASKETBALL -> new StatisticCategory<>(category, BasketballStats.SHEET, basketball);
            case PICKLEBALL -> new StatisticCategory<>(category, PickleballStats.SHEET, pickleball);
            case TENNIS -> new StatisticCategory<>(category, TennisStats.SHEET, tennis);
            case VOLLEYBALL -> new StatisticCategory<>(category, VolleyballStats.SHEET, volleyball);
            case SOCCER -> new StatisticCategory<>(category, SoccerStats.SHEET, soccer);
            case BASEBALL_BATTING -> new StatisticCategory<>(category, BaseballBattingStats.SHEET, baseballBatting);
            case BASEBALL_PITCHING -> new StatisticCategory<>(category, BaseballPitchingStats.SHEET, baseballPitching);
            case BASEBALL_FIELDING -> new StatisticCategory<>(category, BaseballFieldingStats.SHEET, baseballFielding);
            case FOOTBALL_OFFENSIVE ->
                new StatisticCategory<>(category, FootballOffensiveStats.SHEET, footballOffensive);
            case FOOTBALL_DEFENSIVE ->
                new StatisticCategory<>(category, FootballDefensiveStats.SHEET, footballDefensive);
            case FOOTBALL_SPECIAL_TEAMS ->
                new StatisticCategory<>(category, FootballSpecialTeamsStats.SHEET, footballSpecialTeams);
        };
    }
}
