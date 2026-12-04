package com.wilton.playground.league.shared.service.dto;

import com.wilton.playground.league.shared.domain.OwnerType;
import java.time.Instant;

public record CreateInviteLinkRequest(OwnerType ownerType, Long ownerId, Integer maxUses, Instant expiresAt) {}
