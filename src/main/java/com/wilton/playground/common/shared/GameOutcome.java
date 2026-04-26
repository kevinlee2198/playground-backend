package com.wilton.playground.common.shared;

/**
 * Coarse state of a Game's result, used by clients to drive UI states such as
 * "needs score entered", "awaiting opponent confirmation", or "final".
 *
 * <p>Derived per request from {@code Game.gameStatus}, the optional {@code GameResult} row,
 * and sport-specific {@code *TeamMetadata} score presence — never persisted.
 */
public enum GameOutcome {
    /** No GameResult row, no scores entered on any TeamInstance metadata. */
    NOT_REPORTED,
    /** Scores present on TeamInstance metadata but no GameResult row recorded. */
    SCORE_ENTERED,
    /** GameResult row exists with confirmedAt = null. */
    REPORTED_AWAITING_CONFIRM,
    /** GameResult is confirmed and a winner can be derived from scores or forfeit. */
    CONFIRMED_WIN,
    /** GameResult is confirmed and the sport allows a draw with equal scores. */
    CONFIRMED_DRAW,
    /** Game.gameStatus = FORFEITED — winner carried by GameResult.forfeitWinnerTeamInstanceId. */
    FORFEITED
}
