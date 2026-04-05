package com.wilton.playground.statistic.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.statistic.domain.baseball.BaseballBattingStats;
import com.wilton.playground.statistic.service.dto.BaseballBattingStatsSaveRequest;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface BaseballBattingStatsService {
    /**
     * Get baseball batting stats by games and/or players.
     * At least one of gameIds and playerIds must be non-null/non-empty.
     */
    Window<BaseballBattingStats> getStats(
            Set<Long> gameIds,
            Set<Long> playerIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    BaseballBattingStats saveStats(
            BaseballBattingStatsSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    List<BaseballBattingStats> saveStatsBulk(
            Set<BaseballBattingStatsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    List<BaseballBattingStats> deleteStats(Set<Long> gameIds, Set<Long> playerIds, PlaygroundPrincipal principal);
}
