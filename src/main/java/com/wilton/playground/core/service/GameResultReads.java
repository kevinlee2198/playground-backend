package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.GameResult;
import com.wilton.playground.core.service.dto.ShownGameChange;
import com.wilton.playground.core.service.dto.WaitingScore;
import java.util.Collection;
import java.util.Map;
import org.springframework.data.domain.Window;

public interface GameResultReads {

    Map<Long, GameResult> resultsOf(Collection<Long> gameIds);

    Map<Long, Long> winnerSideIdsOf(Collection<Long> gameIds);

    Map<Long, WaitingScore> waitingScores(Collection<Long> gameIds, PlaygroundPrincipal viewer);

    Map<Long, ScoreStep> scoreSteps(Collection<Long> gameIds, PlaygroundPrincipal viewer);

    Window<ShownGameChange> changes(
            Long gameId, Scrollable scrollable, PlaygroundPrincipal viewer, BlockedUserContext viewersBlocks);
}
