package com.wilton.playground.league.exception;

public class InvitationNotFoundException extends RuntimeException {

    private final Long invitationId;

    public InvitationNotFoundException(Long invitationId) {
        super("Invitation " + invitationId + " not found");
        this.invitationId = invitationId;
    }

    public InvitationNotFoundException(String message) {
        super(message);
        this.invitationId = null;
    }

    public Long getInvitationId() {
        return invitationId;
    }
}
