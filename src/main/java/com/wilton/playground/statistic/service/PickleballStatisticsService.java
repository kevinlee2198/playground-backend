package com.wilton.playground.statistic.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.statistic.domain.pickleball.PickleballStatistics;
import com.wilton.playground.statistic.service.dto.PickleballStatisticsSaveRequest;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface PickleballStatisticsService {

    Window<PickleballStatistics> getStatistics(
            Set<Long> gameIds,
            Set<Long> playerIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    PickleballStatistics saveStatistics(
            PickleballStatisticsSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    List<PickleballStatistics> saveStatisticsBulk(
            Set<PickleballStatisticsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    List<PickleballStatistics> deleteStatistics(Set<Long> gameIds, Set<Long> playerIds, PlaygroundPrincipal principal);
}
