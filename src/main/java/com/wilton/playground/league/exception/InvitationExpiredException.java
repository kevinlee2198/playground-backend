package com.wilton.playground.league.exception;

public class InvitationExpiredException extends RuntimeException {

    private final Long invitationId;

    public InvitationExpiredException(Long invitationId) {
        super("Invitation " + invitationId + " has expired");
        this.invitationId = invitationId;
    }

    public Long getInvitationId() {
        return invitationId;
    }
}
