package com.wilton.playground.league.competition.controller.dto;

import com.wilton.playground.core.controller.dto.GameSportInputGraphQLDto;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record CreateLeagueInputGraphQLDto(
        @NotNull UUID requestId,
        Long organizationId,
        String name,
        String sportSubtype,
        String description,
        LeagueVisibility visibility,
        String timezone,
        GameSportInputGraphQLDto gameDefaults,
        String firstSeasonName) {}
