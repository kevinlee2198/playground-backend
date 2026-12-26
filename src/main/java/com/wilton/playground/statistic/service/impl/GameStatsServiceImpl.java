package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.statistic.repository.BaseballBattingStatsRepository;
import com.wilton.playground.statistic.repository.BaseballFieldingStatsRepository;
import com.wilton.playground.statistic.repository.BaseballPitchingStatsRepository;
import com.wilton.playground.statistic.repository.BasketballStatsRepository;
import com.wilton.playground.statistic.repository.FootballDefensiveStatsRepository;
import com.wilton.playground.statistic.repository.FootballOffensiveStatsRepository;
import com.wilton.playground.statistic.repository.FootballSpecialTeamsStatsRepository;
import com.wilton.playground.statistic.repository.PickleballStatsRepository;
import com.wilton.playground.statistic.repository.StatisticRepository;
import com.wilton.playground.statistic.repository.TennisStatsRepository;
import com.wilton.playground.statistic.repository.VolleyballStatsRepository;
import com.wilton.playground.statistic.service.GameStatsService;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
class GameStatsServiceImpl implements GameStatsService {

    private final Map<StatCategory, StatisticRepository<?>> repositories = new EnumMap<>(StatCategory.class);

    @Autowired
    GameStatsServiceImpl(
            BasketballStatsRepository basketballStatsRepository,
            PickleballStatsRepository pickleballStatsRepository,
            TennisStatsRepository tennisStatsRepository,
            VolleyballStatsRepository volleyballStatsRepository,
            BaseballBattingStatsRepository baseballBattingStatsRepository,
            BaseballPitchingStatsRepository baseballPitchingStatsRepository,
            BaseballFieldingStatsRepository baseballFieldingStatsRepository,
            FootballOffensiveStatsRepository footballOffensiveStatsRepository,
            FootballDefensiveStatsRepository footballDefensiveStatsRepository,
            FootballSpecialTeamsStatsRepository footballSpecialTeamsStatsRepository) {
        repositories.put(StatCategory.BASKETBALL, basketballStatsRepository);
        repositories.put(StatCategory.PICKLEBALL, pickleballStatsRepository);
        repositories.put(StatCategory.TENNIS, tennisStatsRepository);
        repositories.put(StatCategory.VOLLEYBALL, volleyballStatsRepository);
        repositories.put(StatCategory.BASEBALL_BATTING, baseballBattingStatsRepository);
        repositories.put(StatCategory.BASEBALL_PITCHING, baseballPitchingStatsRepository);
        repositories.put(StatCategory.BASEBALL_FIELDING, baseballFieldingStatsRepository);
        repositories.put(StatCategory.FOOTBALL_OFFENSIVE, footballOffensiveStatsRepository);
        repositories.put(StatCategory.FOOTBALL_DEFENSIVE, footballDefensiveStatsRepository);
        repositories.put(StatCategory.FOOTBALL_SPECIAL_TEAMS, footballSpecialTeamsStatsRepository);
    }

    @Override
    public void deleteRows(Long gameId, SportType sportType, Set<Long> userIds) {
        for (StatCategory category : StatCategory.of(sportType)) {
            repositories.get(category).deleteForGameAndUsers(gameId, userIds);
        }
    }
}
