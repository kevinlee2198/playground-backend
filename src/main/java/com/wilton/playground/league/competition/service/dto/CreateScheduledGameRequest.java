package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.GameKind;
import java.time.LocalDateTime;
import java.util.Objects;

public record CreateScheduledGameRequest(
        Long seasonId,
        Long homeTeamId,
        Long awayTeamId,
        LocalDateTime localStart,
        String description,
        Place place,
        GameVisibility visibility,
        GameKind kind) {

    public CreateScheduledGameRequest {
        visibility = Objects.requireNonNullElse(visibility, GameVisibility.PUBLIC);
        kind = Objects.requireNonNullElse(kind, GameKind.REGULAR);
    }

    public CreateScheduledGameRequest withPlace(Place newPlace) {
        return new CreateScheduledGameRequest(
                seasonId, homeTeamId, awayTeamId, localStart, description, newPlace, visibility, kind);
    }
}
