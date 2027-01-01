package com.wilton.playground.league.shared.service.dto;

import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.shared.domain.Community;

public record InviteLinkDestination(
        Community community, boolean viewerIsIn, LeagueTeam team, LeagueTeam viewerTeam, boolean canBeCaptain) {}
