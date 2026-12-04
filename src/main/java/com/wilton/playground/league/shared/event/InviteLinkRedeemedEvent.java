package com.wilton.playground.league.shared.event;

import com.wilton.playground.league.shared.domain.OwnerType;

public record InviteLinkRedeemedEvent(
        Long inviteLinkId, OwnerType ownerType, Long ownerId, Long createdById, Long redeemedByUserId) {}
