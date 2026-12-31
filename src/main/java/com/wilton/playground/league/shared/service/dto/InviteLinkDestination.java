package com.wilton.playground.league.shared.service.dto;

import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.shared.domain.Community;

/** Both teams are null for a link that is not a team's, and `viewerTeam` also when no other team is in the way. */
public record InviteLinkDestination(
        Community community, LeagueTeam team, LeagueTeam viewerTeam, boolean canBeCaptain) {}
