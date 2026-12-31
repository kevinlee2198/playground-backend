package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameResult;
import java.util.Collection;
import java.util.Map;

/** Every act on the result of a game, each asked and written once. */
public interface GameResults {

    Game report(Long gameId, Map<Long, Integer> totalsBySideId, PlaygroundPrincipal principal);

    Game confirm(Long gameId, Map<Long, Integer> totalsSeen, PlaygroundPrincipal principal);

    Game dispute(Long gameId, String note, PlaygroundPrincipal principal);

    Game withdraw(Long gameId, PlaygroundPrincipal principal);

    Game reopen(Long gameId, String reason, PlaygroundPrincipal principal);

    /** @param winnerSideId null when both teams forfeited */
    Game forfeit(Long gameId, Long winnerSideId, PlaygroundPrincipal principal);

    /** @param winnerSideId null when nobody says who won */
    Game recordWithoutScore(Long gameId, Long winnerSideId, PlaygroundPrincipal principal);

    /** Holds no entry for a game about which nothing was sent, confirmed or stated. */
    Map<Long, GameResult> resultsOf(Collection<Long> gameIds);

    /** The winner that was stated, or else the one the score gives. Holds no entry for a game without a winner. */
    Map<Long, Long> winnerSideIdsOf(Collection<Long> gameIds);
}
