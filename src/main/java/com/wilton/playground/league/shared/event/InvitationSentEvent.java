package com.wilton.playground.league.shared.event;

import com.wilton.playground.league.shared.domain.OwnerType;

public record InvitationSentEvent(
        Long invitationId, OwnerType ownerType, Long ownerId, Long inviteeUserId, Long invitedById) {}
