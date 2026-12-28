package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.queryplan.SqlFragment;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.repository.GamePlaceRow;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

final class OpenPlaces {

    private static final Set<GameStatus> OPEN_DURING = EnumSet.of(GameStatus.SCHEDULED, GameStatus.IN_PROGRESS);

    private static final Duration OPEN_AFTER_THE_END = Duration.ofDays(1);

    private OpenPlaces() {}

    static boolean isOpen(GamePlaceRow game, Instant now) {
        Instant end = Objects.requireNonNullElse(game.getEndDate(), game.getStartDate());
        return OPEN_DURING.contains(game.getGameStatus()) && end.isAfter(now.minus(OPEN_AFTER_THE_END));
    }

    static SqlFragment isOpen(Instant now) {
        return new SqlFragment(
                "(g.game_status IN (:openDuring) AND COALESCE(g.end_date, g.start_date) > :openWhenEndedAfter)",
                Map.of(
                        "openDuring",
                        OPEN_DURING.stream().map(GameStatus::name).toList(),
                        "openWhenEndedAfter",
                        now.minus(OPEN_AFTER_THE_END)));
    }
}
