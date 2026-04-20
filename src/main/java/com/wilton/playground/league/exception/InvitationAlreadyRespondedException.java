package com.wilton.playground.league.exception;

import com.wilton.playground.league.shared.domain.InvitationStatus;

/**
 * Thrown when a response action (accept / decline / revoke) is attempted on an invitation that
 * is no longer in {@link InvitationStatus#SENT} state.
 */
public class InvitationAlreadyRespondedException extends RuntimeException {

    private final Long invitationId;
    private final InvitationStatus currentStatus;

    public InvitationAlreadyRespondedException(Long invitationId, InvitationStatus currentStatus) {
        super("Invitation " + invitationId + " is already in status " + currentStatus);
        this.invitationId = invitationId;
        this.currentStatus = currentStatus;
    }

    public Long getInvitationId() {
        return invitationId;
    }

    public InvitationStatus getCurrentStatus() {
        return currentStatus;
    }
}
