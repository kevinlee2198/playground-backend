package com.wilton.playground.league.exception;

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
