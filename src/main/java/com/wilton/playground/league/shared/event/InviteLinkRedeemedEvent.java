package com.wilton.playground.league.shared.event;

import com.wilton.playground.league.shared.domain.OwnerType;
import java.util.UUID;

public record InviteLinkRedeemedEvent(
        UUID eventId, Long inviteLinkId, OwnerType ownerType, Long ownerId, Long createdById, Long redeemedByUserId) {

    public InviteLinkRedeemedEvent(
            Long inviteLinkId, OwnerType ownerType, Long ownerId, Long createdById, Long redeemedByUserId) {
        this(UUID.randomUUID(), inviteLinkId, ownerType, ownerId, createdById, redeemedByUserId);
    }
}
