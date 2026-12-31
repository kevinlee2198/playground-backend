package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameResult;
import java.util.Collection;
import java.util.Map;

public interface GameResults {

    Game report(Long gameId, Map<Long, Integer> totalsBySideId, PlaygroundPrincipal principal);

    Game confirm(Long gameId, Map<Long, Integer> totalsSeen, PlaygroundPrincipal principal);

    Game dispute(Long gameId, String note, PlaygroundPrincipal principal);

    Game withdraw(Long gameId, PlaygroundPrincipal principal);

    Game reopen(Long gameId, String reason, PlaygroundPrincipal principal);

    Game forfeit(Long gameId, Long winnerSideId, PlaygroundPrincipal principal);

    Game recordWithoutScore(Long gameId, Long winnerSideId, PlaygroundPrincipal principal);

    Map<Long, GameResult> resultsOf(Collection<Long> gameIds);

    Map<Long, Long> winnerSideIdsOf(Collection<Long> gameIds);
}
