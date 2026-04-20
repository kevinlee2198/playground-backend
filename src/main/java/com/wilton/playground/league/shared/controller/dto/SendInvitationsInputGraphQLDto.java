package com.wilton.playground.league.shared.controller.dto;

import com.wilton.playground.league.shared.domain.MembershipRole;
import java.util.List;

public record SendInvitationsInputGraphQLDto(
        OwnerRefInputGraphQLDto owner, List<InvitationRecipientInputGraphQLDto> recipients, MembershipRole role) {}
