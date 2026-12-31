package com.wilton.playground.league.shared.controller.dto;

import com.wilton.playground.league.competition.domain.LeagueTeam;

public record InviteLinkTeamGraphQLDto(String name) {

    public static InviteLinkTeamGraphQLDto of(LeagueTeam team) {
        return team == null ? null : new InviteLinkTeamGraphQLDto(team.getName());
    }
}
