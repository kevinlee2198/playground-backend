package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.statistic.domain.basketball.BasketballStats;
import com.wilton.playground.statistic.repository.BasketballStatsRepository;
import com.wilton.playground.statistic.service.BasketballStatsService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
class BasketballStatsServiceImpl extends AbstractStatisticService<BasketballStats> implements BasketballStatsService {

    @Autowired
    BasketballStatsServiceImpl(
            BasketballStatsRepository repository,
            StatisticSaver statisticSaver,
            PermissionService permissionService,
            GamePermissionPrincipals gamePermissionPrincipals) {
        super(
                new StatisticCategory<>("basketball-stats", StatCategory.BASKETBALL, BasketballStats.SHEET, repository),
                statisticSaver,
                permissionService,
                gamePermissionPrincipals);
    }
}
