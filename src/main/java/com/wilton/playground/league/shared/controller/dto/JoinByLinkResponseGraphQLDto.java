package com.wilton.playground.league.shared.controller.dto;

import com.wilton.playground.league.competition.controller.dto.LeagueTeamGraphQLDto;

public record JoinByLinkResponseGraphQLDto(CommunityGraphQLDto community, LeagueTeamGraphQLDto team) {}
