package com.wilton.playground.league.shared.event;

import com.wilton.playground.league.shared.domain.OwnerType;

/**
 * Published when {@code InviteLinkService.redeemInviteLink} records a new redemption. A repeat
 * visit by a prior redeemer is a silent no-op and publishes nothing (requirements Q4). Drives
 * notification #4 {@code INVITE_LINK_REDEEMED} to the link's creator.
 */
public record InviteLinkRedeemedEvent(
        Long inviteLinkId, OwnerType ownerType, Long ownerId, Long createdById, Long redeemedByUserId) {}
