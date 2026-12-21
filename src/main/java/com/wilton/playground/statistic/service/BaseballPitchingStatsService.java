package com.wilton.playground.statistic.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.statistic.domain.baseball.BaseballPitchingStats;
import com.wilton.playground.statistic.service.dto.BaseballPitchingStatsSaveRequest;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Window;

public interface BaseballPitchingStatsService {
    default Window<BaseballPitchingStats> getStats(
            Set<Long> gameIds,
            Set<Long> userIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        return getStats(gameIds, userIds, scrollable, principal, blockedUserContext, Set.of());
    }

    Window<BaseballPitchingStats> getStats(
            @Nullable Set<Long> gameIds,
            @Nullable Set<Long> userIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext,
            Set<Long> linkGrantedGameIds);

    BaseballPitchingStats saveStats(
            BaseballPitchingStatsSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    List<BaseballPitchingStats> saveStatsBulk(
            Set<BaseballPitchingStatsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    List<BaseballPitchingStats> deleteStats(Set<Long> gameIds, Set<Long> userIds, PlaygroundPrincipal principal);
}
