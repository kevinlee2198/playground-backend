package com.wilton.playground.core.domain;

import com.wilton.playground.common.shared.GameStatus;
import java.time.Instant;

/** A query uses {@link #JPQL} or {@link #SQL} on a game named {@code g} and binds {@code :now}. */
public final class ComingGames {

    public static final String JPQL =
            "g.gameStatus = com.wilton.playground.common.shared.GameStatus.SCHEDULED and g.startDate > :now";

    /** Also the games that somebody cancelled and that can still be on after all. */
    public static final String JPQL_OR_CANCELLED =
            "g.gameStatus in (com.wilton.playground.common.shared.GameStatus.SCHEDULED,"
                    + " com.wilton.playground.common.shared.GameStatus.CANCELLED) and g.startDate > :now";

    public static final String SQL = "g.game_status = 'SCHEDULED' and g.start_date > :now";

    private ComingGames() {}

    public static boolean isComing(Game game, Instant now) {
        return game.getGameStatus() == GameStatus.SCHEDULED
                && game.getStartDate().isAfter(now);
    }

    public static boolean isComingOrCancelled(Game game, Instant now) {
        return isComing(game, now)
                || game.getGameStatus() == GameStatus.CANCELLED
                        && game.getStartDate().isAfter(now);
    }

    public static boolean hasBegun(Game game, Instant now) {
        return game.getGameStatus() != GameStatus.CANCELLED && !isComing(game, now);
    }
}
