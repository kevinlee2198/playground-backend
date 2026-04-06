package com.wilton.playground.statistic.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.statistic.domain.volleyball.VolleyballStats;
import com.wilton.playground.statistic.service.dto.VolleyballStatsSaveRequest;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface VolleyballStatsService {

    Window<VolleyballStats> getStats(
            Set<Long> gameIds,
            Set<Long> playerIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    VolleyballStats saveStats(
            VolleyballStatsSaveRequest request, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext);

    List<VolleyballStats> saveStatsBulk(
            Set<VolleyballStatsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    List<VolleyballStats> deleteStats(Set<Long> gameIds, Set<Long> playerIds, PlaygroundPrincipal principal);
}
