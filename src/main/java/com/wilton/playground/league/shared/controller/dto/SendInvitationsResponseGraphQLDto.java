package com.wilton.playground.league.shared.controller.dto;

import java.util.List;

public record SendInvitationsResponseGraphQLDto(
        List<InvitationGraphQLDto> invitations, List<String> skippedDuplicates) {}
