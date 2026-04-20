package com.wilton.playground.league.shared.service.dto;

import com.wilton.playground.league.shared.domain.InviteLink;

/**
 * Result of {@code InviteLinkService.createInviteLink}. The plaintext token is carried here so
 * controllers can include it in the response exactly once; subsequent reads only return the
 * hashed preview via the entity's getter.
 */
public record CreateInviteLinkResult(InviteLink inviteLink, String plaintextToken) {}
