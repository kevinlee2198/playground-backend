package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.statistic.domain.pickleball.PickleballStats;
import com.wilton.playground.statistic.repository.PickleballStatsRepository;
import com.wilton.playground.statistic.service.PickleballStatsService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
class PickleballStatsServiceImpl extends AbstractStatisticService<PickleballStats> implements PickleballStatsService {

    @Autowired
    PickleballStatsServiceImpl(
            PickleballStatsRepository repository,
            StatisticSaver statisticSaver,
            PermissionService permissionService,
            GamePermissionPrincipals gamePermissionPrincipals) {
        super(
                new StatisticCategory<>("pickleball-stats", StatCategory.PICKLEBALL, PickleballStats.SHEET, repository),
                statisticSaver,
                permissionService,
                gamePermissionPrincipals);
    }
}
