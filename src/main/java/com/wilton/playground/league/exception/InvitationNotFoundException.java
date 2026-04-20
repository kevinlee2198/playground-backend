package com.wilton.playground.league.exception;

/**
 * Thrown when an invitation lookup by id or token does not resolve to a row.
 */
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
