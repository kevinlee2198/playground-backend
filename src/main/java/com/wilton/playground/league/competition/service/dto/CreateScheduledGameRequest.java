package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.shared.GameVisibility;
import java.time.LocalDateTime;
import java.util.Objects;

public record CreateScheduledGameRequest(
        Long leagueId,
        Long seasonId,
        Long homeTeamId,
        Long awayTeamId,
        LocalDateTime localStart,
        String description,
        Location location,
        GameVisibility visibility) {

    public CreateScheduledGameRequest {
        visibility = Objects.requireNonNullElse(visibility, GameVisibility.PUBLIC);
    }
}
