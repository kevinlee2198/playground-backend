package com.wilton.playground.league.shared.service.dto;

import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.domain.OwnerType;
import java.util.List;

/**
 * Service-level request for {@code InvitationService.sendInvitations}. Carries the validated
 * owner reference and role from the controller; the service performs batch-cap, dedupe, and
 * rate-limit checks before persisting.
 */
public record SendInvitationsRequest(
        OwnerType ownerType, Long ownerId, List<InvitationRecipient> recipients, MembershipRole role) {}
