package com.wilton.playground.league.shared.event;

import com.wilton.playground.league.shared.domain.OwnerType;

/**
 * Published when {@code InvitationService.acceptInvitation} succeeds. Drives notification #2
 * {@code INVITATION_ACCEPTED} to the inviter. The membership itself is reported separately by the
 * owning aggregate's membership-changed event.
 */
public record InvitationAcceptedEvent(
        Long invitationId, OwnerType ownerType, Long ownerId, Long invitedById, Long acceptedByUserId) {}
