package com.wilton.playground.league.competition.controller.dto;

public record SwapLeagueTeamPlayerResponseGraphQLDto(
        LeagueTeamRosterGraphQLDto removedEntry, LeagueTeamRosterGraphQLDto addedEntry) {}
