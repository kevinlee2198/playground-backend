package com.wilton.playground.statistic.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.statistic.domain.pickleball.PickleballStats;
import com.wilton.playground.statistic.service.dto.PickleballStatsSaveRequest;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Window;

public interface PickleballStatsService {

    default Window<PickleballStats> getStats(
            Set<Long> gameIds,
            Set<Long> userIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        return getStats(gameIds, userIds, scrollable, principal, blockedUserContext, Set.of());
    }

    Window<PickleballStats> getStats(
            @Nullable Set<Long> gameIds,
            @Nullable Set<Long> userIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext,
            Set<Long> linkGrantedGameIds);

    PickleballStats saveStats(
            PickleballStatsSaveRequest request, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext);

    List<PickleballStats> saveStatsBulk(
            Set<PickleballStatsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    List<PickleballStats> deleteStats(Set<Long> gameIds, Set<Long> userIds, PlaygroundPrincipal principal);
}
