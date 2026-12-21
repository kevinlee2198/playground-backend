package com.wilton.playground.statistic.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.statistic.domain.football.FootballOffensiveStats;
import com.wilton.playground.statistic.service.dto.FootballOffensiveStatsSaveRequest;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Window;

public interface FootballOffensiveStatsService {
    default Window<FootballOffensiveStats> getStats(
            Set<Long> gameIds,
            Set<Long> userIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        return getStats(gameIds, userIds, scrollable, principal, blockedUserContext, Set.of());
    }

    Window<FootballOffensiveStats> getStats(
            @Nullable Set<Long> gameIds,
            @Nullable Set<Long> userIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext,
            Set<Long> linkGrantedGameIds);

    FootballOffensiveStats saveStats(
            FootballOffensiveStatsSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    List<FootballOffensiveStats> saveStatsBulk(
            Set<FootballOffensiveStatsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    List<FootballOffensiveStats> deleteStats(Set<Long> gameIds, Set<Long> userIds, PlaygroundPrincipal principal);
}
