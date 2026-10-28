package com.wilton.playground.league.competition.domain;

import com.wilton.playground.common.shared.GameStatus;
import org.jspecify.annotations.Nullable;

/** Total projection of a Game's status and optional result row onto {@link GameOutcome}. */
public final class GameOutcomes {

    private GameOutcomes() {}

    /**
     * @param status the game's authoritative status
     * @param resultOrNull the readable result row, or null when none exists or the viewer cannot read the league
     * @param winnerDerivable whether the currently-entered scores yield a winner
     */
    public static GameOutcome derive(GameStatus status, @Nullable GameResult resultOrNull, boolean winnerDerivable) {
        if (status == GameStatus.FORFEITED) {
            return GameOutcome.FORFEITED;
        }
        if (status == GameStatus.CANCELLED) {
            return GameOutcome.CANCELLED;
        }
        if (resultOrNull == null) {
            return winnerDerivable ? GameOutcome.SCORE_ENTERED : GameOutcome.NOT_REPORTED;
        }
        return resultOrNull.getConfirmedAt() == null ? GameOutcome.REPORTED_AWAITING_CONFIRM : GameOutcome.CONFIRMED;
    }
}
