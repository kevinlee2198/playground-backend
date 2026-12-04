package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.league.competition.domain.LeagueTeamRoster;

public record SwapLeagueTeamPlayerResult(LeagueTeamRoster removedEntry, LeagueTeamRoster addedEntry) {}
