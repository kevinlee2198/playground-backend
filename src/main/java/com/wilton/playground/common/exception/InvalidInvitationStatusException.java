package com.wilton.playground.common.exception;

import com.wilton.playground.core.domain.GameInvitationStatus;

public class InvalidInvitationStatusException extends RuntimeException {
    private final GameInvitationStatus currentStatus;

    public InvalidInvitationStatusException(GameInvitationStatus currentStatus) {
        super("Invitation is in " + currentStatus + " status and cannot be modified");
        this.currentStatus = currentStatus;
    }

    public GameInvitationStatus getCurrentStatus() {
        return currentStatus;
    }
}
