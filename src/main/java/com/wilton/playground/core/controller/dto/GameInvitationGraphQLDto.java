package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.core.GameInvitationStatus;
import java.time.Instant;

public record GameInvitationGraphQLDto(
        Long id,
        Long gameId,
        String inviterId,
        String inviteeId,
        GameInvitationStatus status,
        Instant acceptedDate,
        Instant createdDate) {}
