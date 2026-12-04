package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.league.competition.domain.LeagueTeam;

public sealed interface DeleteLeagueTeamResult {

    record HardDeleted(Long teamId) implements DeleteLeagueTeamResult {}

    record Archived(LeagueTeam team) implements DeleteLeagueTeamResult {}
}
