package com.wilton.playground.league.exception;

/**
 * Thrown when an invite-link redeem is attempted against a link whose {@code revokedAt} is set.
 */
public class InviteLinkRevokedException extends RuntimeException {

    private final Long linkId;

    public InviteLinkRevokedException(Long linkId) {
        super("InviteLink " + linkId + " has been revoked");
        this.linkId = linkId;
    }

    public Long getLinkId() {
        return linkId;
    }
}
