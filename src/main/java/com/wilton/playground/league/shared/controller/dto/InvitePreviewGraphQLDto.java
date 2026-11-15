package com.wilton.playground.league.shared.controller.dto;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.domain.InviteTokenKind;
import com.wilton.playground.league.shared.domain.OwnerType;
import java.time.Instant;
import java.util.List;

public record InvitePreviewGraphQLDto(
        String ownerName,
        OwnerType ownerType,
        SportType sport,
        int memberCount,
        Long invitedByUserId,
        List<Long> displayAdminUserIds,
        InviteTokenKind kind,
        InvitationStatus status,
        Instant expiresAt,
        Integer usesRemaining,
        boolean ownerArchived) {}
