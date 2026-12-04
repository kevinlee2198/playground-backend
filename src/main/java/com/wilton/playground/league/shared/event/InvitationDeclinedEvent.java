package com.wilton.playground.league.shared.event;

import com.wilton.playground.league.shared.domain.OwnerType;

public record InvitationDeclinedEvent(
        Long invitationId, OwnerType ownerType, Long ownerId, Long invitedById, Long declinedByUserId) {}
