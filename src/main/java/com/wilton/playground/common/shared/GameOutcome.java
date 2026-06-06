package com.wilton.playground.common.shared;

/**
 * Coarse state of a Game's result, used by clients to drive UI states such as
 * "needs score entered", "awaiting opponent confirmation", or "final".
 *
 * <p>Derived per request from {@code Game.gameStatus} and the optional {@code GameResult} row;
 * never persisted. Once a {@code GameResult} row exists, that row is the source of truth for
 * the outcome — post-confirm score edits do not roll the state back.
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
    /** GameResult is confirmed with a derivable winner (or admin forfeit). */
    CONFIRMED_WIN,
    /** Game.gameStatus = FORFEITED — winner carried by GameResult.forfeitWinnerTeamInstanceId. */
    FORFEITED,
    /** Game.gameStatus = CANCELLED — terminal; the game cannot be reported, confirmed, or won. */
    CANCELLED
}
