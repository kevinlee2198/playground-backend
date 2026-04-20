package com.wilton.playground.league.exception;

/**
 * Thrown when an invite-link redeem is attempted against a link whose {@code expiresAt} is in
 * the past.
 */
public class InviteLinkExpiredException extends RuntimeException {

    private final Long linkId;

    public InviteLinkExpiredException(Long linkId) {
        super("InviteLink " + linkId + " has expired");
        this.linkId = linkId;
    }

    public Long getLinkId() {
        return linkId;
    }
}
