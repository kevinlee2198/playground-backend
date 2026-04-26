package com.wilton.playground.league.competition.controller.dto;

import com.wilton.playground.common.api.geo.dto.LocationInputGraphQLDto;
import com.wilton.playground.common.shared.GameVisibility;
import java.time.Instant;

public record CreateScheduledGameInputGraphQLDto(
        Long leagueId,
        Long seasonId,
        Long homeTeamId,
        Long awayTeamId,
        Instant startDate,
        String description,
        LocationInputGraphQLDto location,
        GameVisibility visibility) {}
