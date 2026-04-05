package com.wilton.playground.statistic.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.statistic.domain.volleyball.VolleyballStatistics;
import com.wilton.playground.statistic.service.dto.VolleyballStatisticsSaveRequest;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface VolleyballStatisticsService {

    Window<VolleyballStatistics> getStatistics(
            Set<Long> gameIds,
            Set<Long> playerIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    VolleyballStatistics saveStatistics(
            VolleyballStatisticsSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    List<VolleyballStatistics> saveStatisticsBulk(
            Set<VolleyballStatisticsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    List<VolleyballStatistics> deleteStatistics(Set<Long> gameIds, Set<Long> playerIds, PlaygroundPrincipal principal);
}
