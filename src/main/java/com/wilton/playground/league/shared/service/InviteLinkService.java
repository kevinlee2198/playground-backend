package com.wilton.playground.league.shared.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.shared.domain.InviteLink;
import com.wilton.playground.league.shared.service.dto.CreateInviteLinkRequest;
import com.wilton.playground.league.shared.service.dto.CreateInviteLinkResult;
import com.wilton.playground.league.shared.service.dto.RedeemInviteLinkResult;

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
}
