package com.wilton.playground.league.shared.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.shared.domain.InviteLink;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.service.dto.CreateInviteLinkRequest;
import com.wilton.playground.league.shared.service.dto.CreateInviteLinkResult;
import com.wilton.playground.league.shared.service.dto.RedeemInviteLinkResult;
import org.springframework.data.domain.Window;

/**
 * Shareable-link lifecycle service. The redeem path performs an atomic decrement on {@code
 * usesRemaining} to guard against concurrent redeems exceeding {@code maxUses}.
 */
public interface InviteLinkService {

    /**
     * Mint a new invite link. Role is always {@code MEMBER} in v1 — links cannot grant admin.
     * The plaintext token is returned once on the result and never again.
     */
    CreateInviteLinkResult createInviteLink(CreateInviteLinkRequest request, PlaygroundPrincipal principal);

    /**
     * Revoke an invite link. Idempotent — revoking an already-revoked link is a no-op.
     */
    InviteLink revokeInviteLink(Long linkId, PlaygroundPrincipal principal);

    /**
     * Redeem a link by token. Performs atomic decrement on {@code usesRemaining}; throws the
     * appropriate exception when the link is exhausted, revoked, or expired. A redeemer who has
     * already redeemed the same link receives {@code alreadyMember = true} with no decrement.
     */
    RedeemInviteLinkResult redeemInviteLink(String token, PlaygroundPrincipal principal);

    /**
     * The owner's links for its admins (Cerbos {@code list}), in {@code scrollable} order. Unless {@code
     * includeInactive}, only links that can still be redeemed (not revoked, expired or exhausted). Anyone else,
     * anonymous included, gets an empty window — no rows are fetched.
     *
     * @param organizationId the league's organization (org admins are league admins); null for a GROUP owner
     */
    Window<InviteLink> listForOwner(
            OwnerType ownerType,
            Long ownerId,
            Long organizationId,
            boolean includeInactive,
            Scrollable scrollable,
            PlaygroundPrincipal principal);
}
