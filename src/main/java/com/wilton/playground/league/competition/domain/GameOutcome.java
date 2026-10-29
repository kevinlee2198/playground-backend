package com.wilton.playground.league.competition.domain;

/**
 * Coarse state of a Game's result, used by clients to drive UI states such as
 * "needs score entered", "awaiting opponent confirmation", or "final".
 *
 * <p>Derived per request from {@code Game.gameStatus} and the optional {@code GameResult} row;
 * never persisted. {@link #CONFIRMED} means the result row is confirmed and the game is
 * FINALIZED. Managers may still edit scores; the winner is always derived from current scores
 * ({@code GameResult.winnerTeamInstance}). Unfinalizing returns the outcome to
 * {@link #REPORTED_AWAITING_CONFIRM}.
 */
public enum GameOutcome {
    /** No GameResult row and no derivable winner from currently-entered scores. */
    NOT_REPORTED,
    /**
     * Sport-specific scores have been entered such that a winner can be derived
     * ({@code GameOutcomeService.getGameWinner} is non-empty), but no GameResult row has been
     * recorded yet. Clients use this to surface a "Report" affordance.
     */
    SCORE_ENTERED,
    /** GameResult row exists with confirmedAt = null. */
    REPORTED_AWAITING_CONFIRM,
    /**
     * Result confirmed; {@code Game.gameStatus} is FINALIZED. {@code GameResult.winnerTeamInstance}
     * may be null if a manager has since edited the scores to a tie.
     */
    CONFIRMED,
    /** Game.gameStatus = FORFEITED — the winner is {@code GameResult.winnerTeamInstance}. */
    FORFEITED,
    /** Game.gameStatus = CANCELLED — terminal; the game cannot be reported, confirmed, or won. */
    CANCELLED
}
