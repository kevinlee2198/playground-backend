package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import java.time.Instant;
import java.util.Collection;
import java.util.List;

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

    /**
     * Cancels, for an owner's archive, each game in {@code gameIds} that is SCHEDULED and starts after {@code
     * archivedAt}, decided from the locked rows: a game that changed after the caller read its id is skipped, never
     * failed. Locks the games in ascending id order. Each cancel is pushed to open game pages after commit ({@link
     * GameEventPublisher#pushAfterCommit}) with no application event, so this notifies nobody.
     *
     * <p>No authorization: for the owner's archive only, inside its transaction ({@code MANDATORY}); no controller
     * exposes this. Precondition: the caller holds the owner row lock and has authorised {@code archive} on the
     * owner. Pass ids from a scalar query, so that no {@code Game} is loaded before the locked load.
     *
     * @param archivedAt the archive's instant; only games starting strictly after it are cancelled
     * @param actorId the user archiving the owner
     * @return the cancelled ids, in ascending order
     */
    List<Long> cancelForOwnerArchive(Collection<Long> gameIds, Instant archivedAt, Long actorId);
}
