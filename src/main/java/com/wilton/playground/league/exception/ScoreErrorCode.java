package com.wilton.playground.league.exception;

/**
 * Discriminator for {@link ScoreValidationException} and {@link TeamScoreException}. Mirrored
 * 1:1 by the {@code ScoreErrorCode} enum on the GraphQL surface so clients can switch on a
 * stable code instead of parsing messages.
 */
public enum ScoreErrorCode {
    /** The {@code SportScoreInput} branch chosen does not match the game's sport. */
    SPORT_MISMATCH,
    /** The score input did not provide exactly two team-score entries. */
    WRONG_TEAM_COUNT,
    /** Both team-score entries reference the same {@code teamInstanceId}. */
    DUPLICATE_TEAM,
    /** A {@code teamInstanceId} in the input does not belong to the target game. */
    TEAM_NOT_ON_GAME,
    /** A score value was negative. */
    NEGATIVE_SCORE
}
