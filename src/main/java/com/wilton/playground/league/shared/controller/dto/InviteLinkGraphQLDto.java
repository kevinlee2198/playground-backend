package com.wilton.playground.league.shared.controller.dto;

import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.domain.OwnerType;
import java.time.Instant;

public record InviteLinkGraphQLDto(
        Long id,
        OwnerType ownerType,
        Long ownerId,
        Long createdByUserId,
        String tokenPreview,
        MembershipRole role,
        Integer maxUses,
        Integer usesRemaining,
        Instant expiresAt,
        Instant revokedAt,
        Long revokedByUserId,
        Instant createdDate) {}
