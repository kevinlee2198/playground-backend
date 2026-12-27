package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.league.competition.domain.LeagueVisibility;

public record CreateLeagueRequest(
        Long organizationId,
        String name,
        String sportSubtype,
        String description,
        LeagueVisibility visibility,
        String timezone,
        GameMetadataRequest gameDefaults) {}
