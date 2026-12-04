package com.wilton.playground.league.competition.domain;

import com.wilton.playground.common.shared.GameStatus;
import org.jspecify.annotations.Nullable;

public final class GameOutcomes {

    private GameOutcomes() {}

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
