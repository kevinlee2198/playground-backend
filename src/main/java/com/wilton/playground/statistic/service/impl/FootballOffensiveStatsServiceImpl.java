package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.statistic.domain.football.FootballOffensiveStats;
import com.wilton.playground.statistic.repository.FootballOffensiveStatsRepository;
import com.wilton.playground.statistic.service.FootballOffensiveStatsService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
class FootballOffensiveStatsServiceImpl extends AbstractStatisticService<FootballOffensiveStats>
        implements FootballOffensiveStatsService {

    @Autowired
    FootballOffensiveStatsServiceImpl(
            FootballOffensiveStatsRepository repository,
            StatisticSaver statisticSaver,
            PermissionService permissionService,
            GamePermissionPrincipals gamePermissionPrincipals) {
        super(
                new StatisticCategory<>(
                        "football-offensive-stats",
                        StatCategory.FOOTBALL_OFFENSIVE,
                        FootballOffensiveStats.SHEET,
                        repository),
                statisticSaver,
                permissionService,
                gamePermissionPrincipals);
    }
}
