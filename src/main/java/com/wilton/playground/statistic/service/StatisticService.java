package com.wilton.playground.statistic.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.service.dto.StatsSaveRequest;
import com.wilton.playground.statistic.service.dto.StatsSaveResult;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface StatisticService<T extends AbstractStatistic> {

    Window<T> getStats(
            Set<Long> gameIds,
            Set<Long> userIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext,
            Set<Long> linkGrantedGameIds);

    StatsSaveResult<T> saveStats(
            StatsSaveRequest request, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext);
}
