package com.wilton.playground.league.shared.service.dto;

import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.shared.domain.Community;

public record JoinedByLink(Community community, LeagueTeam team) {}
