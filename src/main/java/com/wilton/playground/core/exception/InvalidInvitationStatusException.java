package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.RefusedException;

public class InvalidInvitationStatusException extends RefusedException {

    public InvalidInvitationStatusException() {
        super("This invitation is no longer open");
    }
}
