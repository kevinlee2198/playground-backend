package com.wilton.playground.league.exception;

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
