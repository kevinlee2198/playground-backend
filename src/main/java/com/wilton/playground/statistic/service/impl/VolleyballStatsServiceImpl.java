package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.statistic.domain.volleyball.VolleyballStats;
import com.wilton.playground.statistic.repository.VolleyballStatsRepository;
import com.wilton.playground.statistic.service.VolleyballStatsService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
class VolleyballStatsServiceImpl extends AbstractStatisticService<VolleyballStats> implements VolleyballStatsService {

    @Autowired
    VolleyballStatsServiceImpl(
            VolleyballStatsRepository repository,
            StatisticSaver statisticSaver,
            PermissionService permissionService,
            GamePermissionPrincipals gamePermissionPrincipals) {
        super(
                new StatisticCategory<>("volleyball-stats", StatCategory.VOLLEYBALL, VolleyballStats.SHEET, repository),
                statisticSaver,
                permissionService,
                gamePermissionPrincipals);
    }
}
