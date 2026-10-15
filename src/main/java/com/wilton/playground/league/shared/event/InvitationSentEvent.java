package com.wilton.playground.league.shared.event;

import com.wilton.playground.league.shared.domain.OwnerType;

/**
 * Published once per invitation persisted by {@code InvitationService.sendInvitations} (not for
 * skipped duplicates, not on resend). Drives notification #1 {@code INVITATION_RECEIVED}.
 * {@code inviteeUserId} is null for an email-only invitation, which produces no in-app notification
 * in v1 (email delivery is deferred).
 */
public record InvitationSentEvent(
        Long invitationId, OwnerType ownerType, Long ownerId, Long inviteeUserId, Long invitedById) {}
