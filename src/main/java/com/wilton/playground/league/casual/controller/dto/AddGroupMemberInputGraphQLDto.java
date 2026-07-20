package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.shared.controller.dto.InvitationRecipientInputGraphQLDto;

public record AddGroupMemberInputGraphQLDto(
        Long groupId, InvitationRecipientInputGraphQLDto recipient, GroupRole role) {}
