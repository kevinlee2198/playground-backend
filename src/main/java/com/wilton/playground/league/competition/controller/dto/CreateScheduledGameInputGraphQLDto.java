package com.wilton.playground.league.competition.controller.dto;

import com.wilton.playground.common.api.HasPlaceInput;
import com.wilton.playground.common.api.geo.dto.PlaceInputGraphQLDto;
import com.wilton.playground.common.shared.GameVisibility;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public record CreateScheduledGameInputGraphQLDto(
        Long leagueId,
        Long seasonId,
        Long homeTeamId,
        Long awayTeamId,
        LocalDateTime localStart,
        String description,
        @Valid PlaceInputGraphQLDto place,
        @Size(max = 50) String court,
        GameVisibility visibility)
        implements HasPlaceInput {}
