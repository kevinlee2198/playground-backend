package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.league.competition.domain.LeagueVisibility;

public record UpdateLeagueRequest(
        Long leagueId,
        String name,
        String description,
        LeagueVisibility visibility,
        String timezone,
        StatEntryMode statEntryMode) {}
