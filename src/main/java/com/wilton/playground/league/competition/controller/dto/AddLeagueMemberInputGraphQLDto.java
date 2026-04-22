package com.wilton.playground.league.competition.controller.dto;

import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.shared.controller.dto.InvitationRecipientInputGraphQLDto;

public record AddLeagueMemberInputGraphQLDto(
        Long leagueId, InvitationRecipientInputGraphQLDto recipient, LeagueRole role) {}
