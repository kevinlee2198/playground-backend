package com.wilton.playground.league.competition.controller.dto;

import com.wilton.playground.core.controller.dto.GameSportInputGraphQLDto;
import com.wilton.playground.league.competition.domain.LeagueVisibility;

public record CreateLeagueInputGraphQLDto(
        Long organizationId,
        String name,
        String sportSubtype,
        String description,
        LeagueVisibility visibility,
        String timezone,
        GameSportInputGraphQLDto gameDefaults) {}
