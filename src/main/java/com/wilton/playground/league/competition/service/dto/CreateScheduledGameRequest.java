package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.shared.GameVisibility;
import java.time.Instant;

/**
 * Service-layer request for {@link com.wilton.playground.league.competition.service.LeagueScheduleService#createScheduledGame}.
 * The two team IDs identify the {@code LeagueTeam} rows playing each other; the schedule service
 * snapshots each team's current roster + name + color onto the {@code TeamInstance} rows it
 * creates for the new Game.
 */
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
