package com.wilton.playground.statistic.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.statistic.domain.basketball.BasketballBoxScore;
import com.wilton.playground.statistic.service.dto.BasketballBoxScoreSaveRequest;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface BasketballBoxScoreService {
    Window<BasketballBoxScore> getBoxScores(
            Set<Long> gameIds,
            Set<Long> playerIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    BasketballBoxScore saveBoxScore(
            BasketballBoxScoreSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    List<BasketballBoxScore> saveBoxScores(
            Set<BasketballBoxScoreSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext);

    List<BasketballBoxScore> deleteBoxScores(Set<Long> gameIds, Set<Long> playerIds, PlaygroundPrincipal principal);
}
