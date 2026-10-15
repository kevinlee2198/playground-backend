package com.wilton.playground.league.shared.event;

import com.wilton.playground.league.shared.domain.OwnerType;

/**
 * Published when {@code InvitationService.declineInvitation} succeeds. Drives notification #3
 * {@code INVITATION_DECLINED} to the inviter.
 */
public record InvitationDeclinedEvent(
        Long invitationId, OwnerType ownerType, Long ownerId, Long invitedById, Long declinedByUserId) {}
