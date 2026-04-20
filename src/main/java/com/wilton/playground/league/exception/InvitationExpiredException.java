package com.wilton.playground.league.exception;

/**
 * Thrown when an accept / decline / resend is attempted on an invitation whose {@code expiresAt}
 * is in the past.
 */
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
