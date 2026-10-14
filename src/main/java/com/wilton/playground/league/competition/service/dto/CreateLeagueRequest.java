package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.shared.service.dto.GameDefaults;

public record CreateLeagueRequest(
        Long organizationId,
        String name,
        SportType sportType,
        String sportSubtype,
        String description,
        LeagueVisibility visibility,
        String timezone,
        Long logoResourceId,
        GameDefaults gameDefaults) {}
