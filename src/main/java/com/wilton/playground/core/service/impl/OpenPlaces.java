package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.queryplan.SqlFragment;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GamePlaceRow;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

final class OpenPlaces {

    private static final Set<GameStatus> OPEN_DURING = EnumSet.of(GameStatus.SCHEDULED, GameStatus.IN_PROGRESS);

    private static final Duration OPEN_FOR = Duration.ofDays(1);

    private OpenPlaces() {}

    static boolean isOpen(GamePlaceRow game, Instant now) {
        return isOpen(game.getGameStatus(), game.getStartDate(), game.getEndDate(), game.getStartedAt(), now);
    }

    static boolean isOpen(Game game, Instant now) {
        return isOpen(game.getGameStatus(), game.getStartDate(), game.getEndDate(), game.getStartedAt(), now);
    }

    private static boolean isOpen(
            GameStatus status, Instant startDate, Instant endDate, Instant startedAt, Instant now) {
        Instant openAfter = now.minus(OPEN_FOR);
        return OPEN_DURING.contains(status)
                && (Objects.requireNonNullElse(endDate, startDate).isAfter(openAfter)
                        || startedAt != null && startedAt.isAfter(openAfter));
    }

    static SqlFragment isOpen(Instant now) {
        return new SqlFragment(
                "(g.game_status IN (:openDuring)"
                        + " AND (COALESCE(g.end_date, g.start_date) > :openAfter OR g.started_at > :openAfter))",
                Map.of(
                        "openDuring",
                        OPEN_DURING.stream().map(GameStatus::name).toList(),
                        "openAfter",
                        now.minus(OPEN_FOR)));
    }
}
