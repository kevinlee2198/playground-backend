package com.wilton.playground.statistic.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.statistic.domain.tennis.TennisStatistics;
import com.wilton.playground.statistic.service.dto.TennisStatisticsSaveRequest;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface TennisStatisticsService {

    Window<TennisStatistics> getStatistics(
            Set<Long> gameIds,
            Set<Long> playerIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    TennisStatistics saveStatistics(
            TennisStatisticsSaveRequest request, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext);

    List<TennisStatistics> saveStatisticsBulk(
            Set<TennisStatisticsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    List<TennisStatistics> deleteStatistics(Set<Long> gameIds, Set<Long> playerIds, PlaygroundPrincipal principal);
}
