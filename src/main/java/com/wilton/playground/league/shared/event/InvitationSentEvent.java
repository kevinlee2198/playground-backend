package com.wilton.playground.league.shared.event;

import java.util.UUID;

public record InvitationSentEvent(
        UUID eventId, Long invitationId, Long communityId, Long inviteeUserId, Long invitedById) {

    public InvitationSentEvent(Long invitationId, Long communityId, Long inviteeUserId, Long invitedById) {
        this(UUID.randomUUID(), invitationId, communityId, inviteeUserId, invitedById);
    }
}
