package com.wilton.playground.statistic.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.statistic.domain.volleyball.VolleyballStats;
import com.wilton.playground.statistic.service.dto.VolleyballStatsSaveRequest;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Window;

public interface VolleyballStatsService {

    default Window<VolleyballStats> getStats(
            Set<Long> gameIds,
            Set<Long> userIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        return getStats(gameIds, userIds, scrollable, principal, blockedUserContext, Set.of());
    }

    Window<VolleyballStats> getStats(
            @Nullable Set<Long> gameIds,
            @Nullable Set<Long> userIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext,
            Set<Long> linkGrantedGameIds);

    VolleyballStats saveStats(
            VolleyballStatsSaveRequest request, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext);

    List<VolleyballStats> saveStatsBulk(
            Set<VolleyballStatsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    List<VolleyballStats> deleteStats(Set<Long> gameIds, Set<Long> userIds, PlaygroundPrincipal principal);
}
