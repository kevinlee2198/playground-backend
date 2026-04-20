package com.wilton.playground.league.exception;

/**
 * Thrown when an invite-link redeem is attempted against a link whose {@code usesRemaining} is
 * already 0.
 */
public class InviteLinkExhaustedException extends RuntimeException {

    private final Long linkId;

    public InviteLinkExhaustedException(Long linkId) {
        super("InviteLink " + linkId + " has no remaining redemptions");
        this.linkId = linkId;
    }

    public Long getLinkId() {
        return linkId;
    }
}
