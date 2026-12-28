package com.wilton.playground.league.shared.event;

import com.wilton.playground.league.shared.domain.OwnerType;
import java.util.UUID;

public record InvitationSentEvent(
        UUID eventId, Long invitationId, OwnerType ownerType, Long ownerId, Long inviteeUserId, Long invitedById) {

    public InvitationSentEvent(
            Long invitationId, OwnerType ownerType, Long ownerId, Long inviteeUserId, Long invitedById) {
        this(UUID.randomUUID(), invitationId, ownerType, ownerId, inviteeUserId, invitedById);
    }
}
