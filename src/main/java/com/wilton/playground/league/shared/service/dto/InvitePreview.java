package com.wilton.playground.league.shared.service.dto;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.domain.InviteTokenKind;
import com.wilton.playground.league.shared.domain.OwnerType;
import java.time.Instant;
import java.util.List;

public record InvitePreview(
        String ownerName,
        OwnerType ownerType,
        Long ownerId,
        SportType sport,
        int memberCount,
        Long invitedByUserId,
        List<Long> displayAdminUserIds,
        InviteTokenKind kind,
        InvitationStatus status,
        Instant expiresAt,
        Integer usesRemaining,
        boolean ownerArchived) {}
