package com.wilton.playground.league.shared.event;

import com.wilton.playground.league.shared.domain.OwnerType;
import java.util.UUID;

public record InvitationAcceptedEvent(
        UUID eventId, Long invitationId, OwnerType ownerType, Long ownerId, Long invitedById, Long acceptedByUserId) {

    public InvitationAcceptedEvent(
            Long invitationId, OwnerType ownerType, Long ownerId, Long invitedById, Long acceptedByUserId) {
        this(UUID.randomUUID(), invitationId, ownerType, ownerId, invitedById, acceptedByUserId);
    }
}
