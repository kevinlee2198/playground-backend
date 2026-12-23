package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.LeagueVisibility;

public interface LeagueAuthRow {

    Long getId();

    Long getOrganizationId();

    LeagueVisibility getVisibility();
}
