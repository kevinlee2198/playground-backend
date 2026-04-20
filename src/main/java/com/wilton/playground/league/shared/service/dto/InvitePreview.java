package com.wilton.playground.league.shared.service.dto;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.domain.OwnerType;
import java.time.Instant;
import java.util.List;

/**
 * Service-level view of a token-resolved invitation or invite-link preview. Consumed by the
 * {@code resolveInvite} query to render an accept/decline landing page for not-yet-authenticated
 * recipients.
 *
 * <p>In PR 4 only the fields the shared module can populate are set; {@code ownerName},
 * {@code sport}, {@code memberCount}, and {@code displayAdminUserIds} will be filled by the
 * competition/casual services in later PRs.
 */
public record InvitePreview(
        String ownerName,
        OwnerType ownerType,
        Long ownerId,
        SportType sport,
        int memberCount,
        Long invitedByUserId,
        List<Long> displayAdminUserIds,
        InvitationStatus status,
        Instant expiresAt,
        Integer usesRemaining) {}
