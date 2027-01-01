package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.shared.GameStatus;
import java.time.Instant;
import java.util.List;

public record GamesOfFilter(
        List<GameStatus> statuses,
        Instant startAfter,
        Instant startBefore,
        Long leagueTeamId,
        Long divisionId,
        Boolean needsResult) {

    public static final GamesOfFilter NONE = new GamesOfFilter(null, null, null, null, null, null);
}
