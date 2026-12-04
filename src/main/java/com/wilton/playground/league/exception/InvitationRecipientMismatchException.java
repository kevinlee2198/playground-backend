package com.wilton.playground.league.exception;

public class InvitationRecipientMismatchException extends RuntimeException {

    public InvitationRecipientMismatchException() {
        super("This invitation was sent to a different account.");
    }
}
