package com.wilton.playground.league.competition.controller.dto;

import com.wilton.playground.league.shared.controller.dto.InvitationRecipientInputGraphQLDto;
import com.wilton.playground.league.shared.domain.MembershipRole;

public record AddLeagueMemberInputGraphQLDto(
        Long leagueId, InvitationRecipientInputGraphQLDto recipient, MembershipRole role) {}
