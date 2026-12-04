package com.wilton.playground.league.shared.event;

import com.wilton.playground.league.shared.domain.OwnerType;

public record InvitationAcceptedEvent(
        Long invitationId, OwnerType ownerType, Long ownerId, Long invitedById, Long acceptedByUserId) {}
