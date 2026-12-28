package com.wilton.playground.league.shared.event;

import com.wilton.playground.league.shared.domain.OwnerType;
import java.util.UUID;

public record InvitationDeclinedEvent(
        UUID eventId, Long invitationId, OwnerType ownerType, Long ownerId, Long invitedById, Long declinedByUserId) {

    public InvitationDeclinedEvent(
            Long invitationId, OwnerType ownerType, Long ownerId, Long invitedById, Long declinedByUserId) {
        this(UUID.randomUUID(), invitationId, ownerType, ownerId, invitedById, declinedByUserId);
    }
}
