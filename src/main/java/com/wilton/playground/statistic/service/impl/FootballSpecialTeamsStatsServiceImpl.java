package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.statistic.domain.football.FootballSpecialTeamsStats;
import com.wilton.playground.statistic.repository.FootballSpecialTeamsStatsRepository;
import com.wilton.playground.statistic.service.FootballSpecialTeamsStatsService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
class FootballSpecialTeamsStatsServiceImpl extends AbstractStatisticService<FootballSpecialTeamsStats>
        implements FootballSpecialTeamsStatsService {

    @Autowired
    FootballSpecialTeamsStatsServiceImpl(
            FootballSpecialTeamsStatsRepository repository,
            StatisticSaver statisticSaver,
            PermissionService permissionService,
            GamePermissionPrincipals gamePermissionPrincipals) {
        super(
                new StatisticCategory<>(
                        "football-special-teams-stats",
                        StatCategory.FOOTBALL_SPECIAL_TEAMS,
                        FootballSpecialTeamsStats.SHEET,
                        repository),
                statisticSaver,
                permissionService,
                gamePermissionPrincipals);
    }
}
