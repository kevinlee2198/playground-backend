package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.common.domain.geo.Place;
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
        Place place,
        GameVisibility visibility) {

    public CreateScheduledGameRequest {
        visibility = Objects.requireNonNullElse(visibility, GameVisibility.PUBLIC);
    }

    public CreateScheduledGameRequest withPlace(Place newPlace) {
        return new CreateScheduledGameRequest(
                leagueId, seasonId, homeTeamId, awayTeamId, localStart, description, newPlace, visibility);
    }
}
