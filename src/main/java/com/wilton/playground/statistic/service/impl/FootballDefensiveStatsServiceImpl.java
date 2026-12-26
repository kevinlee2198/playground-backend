package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.statistic.domain.football.FootballDefensiveStats;
import com.wilton.playground.statistic.repository.FootballDefensiveStatsRepository;
import com.wilton.playground.statistic.service.FootballDefensiveStatsService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
class FootballDefensiveStatsServiceImpl extends AbstractStatisticService<FootballDefensiveStats>
        implements FootballDefensiveStatsService {

    @Autowired
    FootballDefensiveStatsServiceImpl(
            FootballDefensiveStatsRepository repository,
            StatisticSaver statisticSaver,
            PermissionService permissionService,
            GamePermissionPrincipals gamePermissionPrincipals) {
        super(
                new StatisticCategory<>(
                        "football-defensive-stats",
                        StatCategory.FOOTBALL_DEFENSIVE,
                        FootballDefensiveStats.SHEET,
                        repository),
                statisticSaver,
                permissionService,
                gamePermissionPrincipals);
    }
}
