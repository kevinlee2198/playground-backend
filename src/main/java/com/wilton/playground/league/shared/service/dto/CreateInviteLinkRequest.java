package com.wilton.playground.league.shared.service.dto;

import com.wilton.playground.league.shared.domain.OwnerType;
import java.time.Instant;

/**
 * Service-level request for {@code InviteLinkService.createInviteLink}.
 *
 * @param ownerType aggregate kind the link targets
 * @param ownerId id of the owning aggregate
 * @param maxUses total redemption cap; {@code null} means unlimited. Must be {@code > 0} when set
 * @param expiresAt expiry instant; {@code null} means the link never expires
 */
public record CreateInviteLinkRequest(OwnerType ownerType, Long ownerId, Integer maxUses, Instant expiresAt) {}
