package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.shared.GameVisibility;
import java.time.Instant;

public record CreateScheduledGameRequest(
        Long leagueId,
        Long seasonId,
        Long homeTeamId,
        Long awayTeamId,
        Instant startDate,
        String description,
        Location location,
        GameVisibility visibility) {

    public CreateScheduledGameRequest {
        if (visibility == null) {
            visibility = GameVisibility.PUBLIC;
        }
    }
}
