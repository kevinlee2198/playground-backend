package com.wilton.playground.core.domain;

import com.wilton.playground.common.shared.GameStatus;
import java.time.Instant;

/**
 * Which games are still ahead: scheduled, with a start after now. A query uses {@link #JPQL} or {@link #SQL} on a game
 * named {@code g} and binds {@code :now}.
 */
public final class ComingGames {

    public static final String JPQL =
            "g.gameStatus = com.wilton.playground.common.shared.GameStatus.SCHEDULED and g.startDate > :now";

    public static final String SQL = "g.game_status = 'SCHEDULED' and g.start_date > :now";

    private ComingGames() {}

    public static boolean isComing(Game game, Instant now) {
        return game.getGameStatus() == GameStatus.SCHEDULED
                && game.getStartDate().isAfter(now);
    }
}
