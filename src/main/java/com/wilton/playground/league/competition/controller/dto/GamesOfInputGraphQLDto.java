package com.wilton.playground.league.competition.controller.dto;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.service.dto.GamesOfFilter;
import java.time.Instant;
import java.util.List;

public record GamesOfInputGraphQLDto(
        List<GameStatus> statuses,
        Instant startAfter,
        Instant startBefore,
        Long leagueTeamId,
        Long divisionId,
        Boolean needsResult) {

    public static GamesOfFilter toFilter(GamesOfInputGraphQLDto input) {
        return input == null
                ? GamesOfFilter.NONE
                : new GamesOfFilter(
                        input.statuses,
                        input.startAfter,
                        input.startBefore,
                        input.leagueTeamId,
                        input.divisionId,
                        input.needsResult);
    }
}
