package com.wilton.playground.league.shared.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.shared.domain.Invitation;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.service.dto.AcceptInvitationRequest;
import com.wilton.playground.league.shared.service.dto.InvitePreview;
import com.wilton.playground.league.shared.service.dto.SendInvitationsRequest;
import com.wilton.playground.league.shared.service.dto.SendInvitationsResult;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.domain.Window;

/**
 * Shared invitation lifecycle service for both League and Group aggregates. Owner discrimination
 * is carried on the {@link Invitation} row itself ({@code ownerType}, {@code ownerId}); routing
 * to aggregate-specific membership creation happens via {@link
 * com.wilton.playground.league.shared.api.LeagueMembershipFacade} / {@link
 * com.wilton.playground.league.shared.api.GroupMembershipFacade} in {@link #acceptInvitation}.
 *
 * <p>Rate limiting and batch-cap enforcement per design §13 and requirements §4.14.
 */
public interface InvitationService {

    /**
     * Persist a batch of new invitations. Enforces the 200-recipient cap, dedupes within the
     * batch, and auto-revokes any prior {@code SENT} invitation for the same (owner, recipient)
     * pair before writing the new row.
     */
    SendInvitationsResult sendInvitations(SendInvitationsRequest request, PlaygroundPrincipal principal);

    /**
     * Re-send a still-pending invitation. Extends {@code expiresAt} and refreshes
     * {@code lastEventAt}. The token is NOT rotated.
     */
    Invitation resendInvitation(Long invitationId, PlaygroundPrincipal principal);

    /**
     * Revoke a still-pending invitation. Terminal transition.
     */
    Invitation revokeInvitation(Long invitationId, PlaygroundPrincipal principal);

    /**
     * Accept an invitation by id or token. On success, transitions to {@code ACCEPTED}, records
     * {@code acceptedByUserId}, and calls the appropriate membership + player facades.
     */
    Invitation acceptInvitation(AcceptInvitationRequest request, PlaygroundPrincipal principal);

    /**
     * Decline an invitation. Terminal transition to {@code DECLINED}.
     */
    Invitation declineInvitation(Long invitationId, PlaygroundPrincipal principal);

    /**
     * The owner's invitations for its admins (Cerbos {@code list}), in {@code scrollable} order. {@code status} null
     * lists every status; {@code SENT} leaves out rows already past {@code expiresAt}, which read as {@code
     * EXPIRED} until the sweep persists it. Anyone else, anonymous included, gets an empty window — no rows are
     * fetched.
     *
     * @param organizationId the league's organization (org admins are league admins); null for a GROUP owner
     */
    Window<Invitation> listForOwner(
            OwnerType ownerType,
            Long ownerId,
            Long organizationId,
            InvitationStatus status,
            Scrollable scrollable,
            PlaygroundPrincipal principal);

    /**
     * Principal-free, for the hourly expiry sweep: persists {@code EXPIRED} on every {@code SENT}
     * invitation past {@code expiresAt}. Reads already report such invitations as expired; this
     * only makes the stored status match. Returns the number of rows updated.
     */
    int expireOverdueInvitations(Instant now);

    /**
     * Resolve a raw token string to a lightweight preview. Works for both {@link Invitation} and
     * {@link com.wilton.playground.league.shared.domain.InviteLink} tokens. Returns {@code
     * Optional.empty()} when the token is unknown, revoked, expired, or otherwise not
     * presentable.
     */
    Optional<InvitePreview> resolveInvite(String token);
}
