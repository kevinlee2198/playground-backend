package com.wilton.playground.core.controller.dto;

import java.util.List;

public record SendGameInvitationsResponseGraphQLDto(
        List<GameInvitationGraphQLDto> invitations, List<Long> notInvited) {}
