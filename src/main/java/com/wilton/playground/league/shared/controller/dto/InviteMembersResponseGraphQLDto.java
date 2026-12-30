package com.wilton.playground.league.shared.controller.dto;

import java.util.List;

public record InviteMembersResponseGraphQLDto(
        List<MemberGraphQLDto> members, List<InvitationGraphQLDto> invitations, List<Long> notInvited) {}
