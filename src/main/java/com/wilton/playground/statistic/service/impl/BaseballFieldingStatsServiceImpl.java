package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.statistic.domain.baseball.BaseballFieldingStats;
import com.wilton.playground.statistic.repository.BaseballFieldingStatsRepository;
import com.wilton.playground.statistic.service.BaseballFieldingStatsService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
class BaseballFieldingStatsServiceImpl extends AbstractStatisticService<BaseballFieldingStats>
        implements BaseballFieldingStatsService {

    @Autowired
    BaseballFieldingStatsServiceImpl(
            BaseballFieldingStatsRepository repository,
            StatisticSaver statisticSaver,
            PermissionService permissionService,
            GamePermissionPrincipals gamePermissionPrincipals) {
        super(
                new StatisticCategory<>(
                        "baseball-fielding-stats",
                        StatCategory.BASEBALL_FIELDING,
                        BaseballFieldingStats.SHEET,
                        repository),
                statisticSaver,
                permissionService,
                gamePermissionPrincipals);
    }
}
