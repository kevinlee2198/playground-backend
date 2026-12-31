package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import java.time.Instant;

public interface GameLifecycleService {
    Game startGame(Long id, Instant eventTime, PlaygroundPrincipal principal);

    Game endGame(Long id, Instant eventTime, PlaygroundPrincipal principal);

    Game finalizeGameResults(Long gameId, PlaygroundPrincipal principal);

    Game unfinalizeGameResults(Long gameId, PlaygroundPrincipal principal);

    /**
     * Moves a game to FINALIZED because a league result was confirmed, and tells open game pages after commit. Call
     * only after the league module has authorised {@code game_result:confirm}; no controller exposes this.
     */
    Game finalizeForConfirmedResult(Long gameId);

    /**
     * Moves a game to FORFEITED and tells open game pages after commit. Call only after the league module has
     * authorised the forfeit and holds the league; no controller exposes this.
     */
    Game forfeit(Long gameId);

    /**
     * Runs the {@link GameFinalizationHook}s, then moves a FINALIZED game back to COMPLETE and tells open game pages
     * after commit. Call only after the league module has authorised {@code game_result:void}; no controller exposes
     * this.
     *
     * @param actorId the user voiding the result
     */
    Game unfinalizeForVoidedResult(Long gameId, Long actorId);

    Game cancelGame(Long gameId, String note, PlaygroundPrincipal principal);

    Game resumeGame(Long gameId, PlaygroundPrincipal principal);
}
