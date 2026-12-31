package com.wilton.playground.league.shared.service.dto;

import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.shared.domain.Community;

/** The team is null for a link that is not a team's. */
public record JoinedByLink(Community community, LeagueTeam team) {}
