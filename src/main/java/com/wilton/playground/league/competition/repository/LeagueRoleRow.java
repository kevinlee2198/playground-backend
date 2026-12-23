package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.LeagueRole;

public interface LeagueRoleRow {

    Long getLeagueId();

    LeagueRole getRole();
}
