package com.wilton.playground.statistic.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.statistic.domain.tennis.TennisStats;
import com.wilton.playground.statistic.service.dto.TennisStatsSaveRequest;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Window;

public interface TennisStatsService {

    default Window<TennisStats> getStats(
            Set<Long> gameIds,
            Set<Long> userIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        return getStats(gameIds, userIds, scrollable, principal, blockedUserContext, Set.of());
    }

    Window<TennisStats> getStats(
            @Nullable Set<Long> gameIds,
            @Nullable Set<Long> userIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext,
            Set<Long> linkGrantedGameIds);

    TennisStats saveStats(
            TennisStatsSaveRequest request, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext);

    List<TennisStats> saveStatsBulk(
            Set<TennisStatsSaveRequest> requests, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext);

    List<TennisStats> deleteStats(Set<Long> gameIds, Set<Long> userIds, PlaygroundPrincipal principal);
}
