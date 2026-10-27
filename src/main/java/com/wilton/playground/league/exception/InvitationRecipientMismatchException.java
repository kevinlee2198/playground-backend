package com.wilton.playground.league.exception;

/**
 * Thrown when the caller may not accept an invitation: they are neither the invited account nor
 * the holder of its token with a verified email matching the invitation's email. The message is
 * fixed copy and never echoes the invited email or account.
 */
public class InvitationRecipientMismatchException extends RuntimeException {

    public InvitationRecipientMismatchException() {
        super("This invitation was sent to a different account.");
    }
}
