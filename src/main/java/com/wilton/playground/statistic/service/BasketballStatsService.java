package com.wilton.playground.statistic.service;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.statistic.domain.basketball.BasketballStats;
import java.util.List;

public interface BasketballStatsService extends StatisticService<BasketballStats> {

    List<BasketballStats> getStatsByIds(
            List<Long> statisticIds, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext);
}
