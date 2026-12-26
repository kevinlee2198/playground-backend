package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.statistic.domain.tennis.TennisStats;
import com.wilton.playground.statistic.repository.TennisStatsRepository;
import com.wilton.playground.statistic.service.TennisStatsService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
class TennisStatsServiceImpl extends AbstractStatisticService<TennisStats> implements TennisStatsService {

    @Autowired
    TennisStatsServiceImpl(
            TennisStatsRepository repository,
            StatisticSaver statisticSaver,
            PermissionService permissionService,
            GamePermissionPrincipals gamePermissionPrincipals) {
        super(
                new StatisticCategory<>("tennis-stats", StatCategory.TENNIS, TennisStats.SHEET, repository),
                statisticSaver,
                permissionService,
                gamePermissionPrincipals);
    }
}
