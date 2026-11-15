package com.wilton.playground.league.shared.service.dto;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.domain.InviteTokenKind;
import com.wilton.playground.league.shared.domain.OwnerType;
import java.time.Instant;
import java.util.List;

/**
 * Service-level view of a token-resolved invitation or invite-link preview. Consumed by the
 * {@code resolveInvite} query to render an accept/decline landing page for not-yet-authenticated
 * recipients.
 *
 * <p>Reachable anonymously, so it carries only what the landing page needs: owner name, sport, a
 * member count that is exact for PUBLIC leagues and coarsened (floor to 5, minimum 5) otherwise,
 * the inviter, and up to three admin user ids by join date.
 */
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
