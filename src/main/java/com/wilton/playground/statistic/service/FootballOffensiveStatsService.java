package com.wilton.playground.statistic.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.statistic.domain.football.FootballOffensiveStats;
import com.wilton.playground.statistic.service.dto.FootballOffensiveStatsSaveRequest;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface FootballOffensiveStatsService {
    /**
     * Get football offensive stats by games and/or players.
     * At least one of gameIds and playerIds must be non-null/non-empty.
     */
    Window<FootballOffensiveStats> getStats(
            Set<Long> gameIds,
            Set<Long> playerIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    FootballOffensiveStats saveStats(
            FootballOffensiveStatsSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    List<FootballOffensiveStats> saveStatsBulk(
            Set<FootballOffensiveStatsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    List<FootballOffensiveStats> deleteStats(Set<Long> gameIds, Set<Long> playerIds, PlaygroundPrincipal principal);
}
