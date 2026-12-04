package com.wilton.playground.league.exception;

import com.wilton.playground.league.shared.domain.InvitationStatus;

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
