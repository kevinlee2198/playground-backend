package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.league.shared.controller.dto.InvitationRecipientInputGraphQLDto;
import com.wilton.playground.league.shared.domain.MembershipRole;

public record AddGroupMemberInputGraphQLDto(
        Long groupId, InvitationRecipientInputGraphQLDto recipient, MembershipRole role) {}
