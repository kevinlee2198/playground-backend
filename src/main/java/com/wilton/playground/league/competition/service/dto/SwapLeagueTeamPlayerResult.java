package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.league.competition.domain.LeagueTeamRoster;

/** Named result for {@code swapTeamPlayer} so callers don't rely on positional list ordering. */
public record SwapLeagueTeamPlayerResult(LeagueTeamRoster removedEntry, LeagueTeamRoster addedEntry) {}
