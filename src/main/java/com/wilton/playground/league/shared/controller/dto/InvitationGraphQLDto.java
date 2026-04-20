package com.wilton.playground.league.shared.controller.dto;

import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.domain.OwnerType;
import java.time.Instant;

public record InvitationGraphQLDto(
        Long id,
        OwnerType ownerType,
        Long ownerId,
        String email,
        Long inviteeUserId,
        Long invitedByUserId,
        MembershipRole role,
        InvitationStatus status,
        Long acceptedByUserId,
        Instant expiresAt,
        Instant sentAt,
        Instant lastEventAt) {}
