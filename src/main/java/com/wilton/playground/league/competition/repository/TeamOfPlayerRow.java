package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.LeagueTeam;

public interface TeamOfPlayerRow {

    Long getLeagueId();

    Long getUserId();

    LeagueTeam getTeam();
}
