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
     * Moves a game to FINALIZED because a league result was confirmed, and publishes {@code
     * GameResultsFinalizedEvent} after commit. Call only after the league module has authorised {@code
     * game_result:confirm}; no controller exposes this.
     */
    Game finalizeForConfirmedResult(Long gameId);

    /**
     * Runs the {@link GameFinalizationHook}s, then moves a FINALIZED game back to COMPLETE and publishes
     * {@code GameResultsUnfinalizedEvent} after commit. Call only after the league module has authorised
     * {@code game_result:void}; no controller exposes this.
     *
     * @param actorId the user voiding the result
     */
    Game unfinalizeForVoidedResult(Long gameId, Long actorId);

    /**
     * Cancels a SCHEDULED game and publishes {@code GameCancelledEvent} once, after commit. Throws
     * {@code GameNotFoundException} when the game is missing or unreadable to the caller, {@code
     * InsufficientGameRoleException} when the caller may read but not cancel it, and {@code
     * InvalidGameStatusTransitionException} when it is not SCHEDULED.
     *
     * @param reason optional free text, at most 1000 characters (validated by the caller)
     */
    Game cancelGame(Long gameId, String reason, PlaygroundPrincipal principal);
}
