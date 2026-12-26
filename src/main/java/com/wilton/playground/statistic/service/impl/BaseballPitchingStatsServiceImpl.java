package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.statistic.domain.baseball.BaseballPitchingStats;
import com.wilton.playground.statistic.repository.BaseballPitchingStatsRepository;
import com.wilton.playground.statistic.service.BaseballPitchingStatsService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
class BaseballPitchingStatsServiceImpl extends AbstractStatisticService<BaseballPitchingStats>
        implements BaseballPitchingStatsService {

    @Autowired
    BaseballPitchingStatsServiceImpl(
            BaseballPitchingStatsRepository repository,
            StatisticSaver statisticSaver,
            PermissionService permissionService,
            GamePermissionPrincipals gamePermissionPrincipals) {
        super(
                new StatisticCategory<>(
                        "baseball-pitching-stats",
                        StatCategory.BASEBALL_PITCHING,
                        BaseballPitchingStats.SHEET,
                        repository),
                statisticSaver,
                permissionService,
                gamePermissionPrincipals);
    }
}
