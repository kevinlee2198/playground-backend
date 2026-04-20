package com.wilton.playground.league.shared.service.dto;

import com.wilton.playground.league.shared.domain.InviteLink;

/**
 * Result of {@code InviteLinkService.redeemInviteLink}.
 *
 * @param inviteLink the persisted link (post-decrement when {@code alreadyMember} is false)
 * @param alreadyMember {@code true} when the caller was already a member of the owning aggregate
 *     and the redeem was a no-op (no decrement)
 */
public record RedeemInviteLinkResult(InviteLink inviteLink, boolean alreadyMember) {}
