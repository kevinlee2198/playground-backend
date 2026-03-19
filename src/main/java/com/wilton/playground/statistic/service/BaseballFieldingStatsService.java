package com.wilton.playground.statistic.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.statistic.domain.baseball.BaseballFieldingStats;
import com.wilton.playground.statistic.service.dto.BaseballFieldingStatsSaveRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.service.BlockedUserContext;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface BaseballFieldingStatsService {
    /**
     * Get baseball fielding stats by games and/or players.
     * At least one of gameIds and playerIds must be non-null/non-empty.
     */
    Window<BaseballFieldingStats> getStats(
            Set<Long> gameIds,
            Set<Long> playerIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    BaseballFieldingStats saveStats(
            BaseballFieldingStatsSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    List<BaseballFieldingStats> saveStatsBulk(
            Set<BaseballFieldingStatsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    List<BaseballFieldingStats> deleteStats(Set<Long> gameIds, Set<Long> playerIds, PlaygroundPrincipal principal);
}
