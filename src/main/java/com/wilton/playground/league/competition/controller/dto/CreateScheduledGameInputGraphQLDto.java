package com.wilton.playground.league.competition.controller.dto;

import com.wilton.playground.common.api.geo.dto.LocationInputGraphQLDto;
import com.wilton.playground.common.shared.GameVisibility;
import java.time.LocalDateTime;

public record CreateScheduledGameInputGraphQLDto(
        Long leagueId,
        Long seasonId,
        Long homeTeamId,
        Long awayTeamId,
        LocalDateTime localStart,
        String description,
        LocationInputGraphQLDto location,
        GameVisibility visibility) {}
