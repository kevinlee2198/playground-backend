package com.wilton.playground.statistic.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.statistic.domain.football.FootballSpecialTeamsStats;
import com.wilton.playground.statistic.service.dto.FootballSpecialTeamsStatsSaveRequest;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface FootballSpecialTeamsStatsService {
    /**
     * Get football special teams stats by games and/or players.
     * At least one of gameIds and playerIds must be non-null/non-empty.
     */
    Window<FootballSpecialTeamsStats> getStats(
            Set<Long> gameIds,
            Set<Long> playerIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    FootballSpecialTeamsStats saveStats(
            FootballSpecialTeamsStatsSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    List<FootballSpecialTeamsStats> saveStatsBulk(
            Set<FootballSpecialTeamsStatsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    List<FootballSpecialTeamsStats> deleteStats(Set<Long> gameIds, Set<Long> playerIds, PlaygroundPrincipal principal);
}
