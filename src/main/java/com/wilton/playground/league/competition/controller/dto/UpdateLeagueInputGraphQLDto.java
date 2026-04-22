package com.wilton.playground.league.competition.controller.dto;

import com.wilton.playground.league.competition.domain.LeagueVisibility;

public record UpdateLeagueInputGraphQLDto(
        Long leagueId,
        String name,
        String description,
        LeagueVisibility visibility,
        String timezone,
        Long logoResourceId,
        Long expectedVersion) {}
