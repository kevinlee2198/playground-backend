package com.wilton.playground.league.exception;

/**
 * Thrown when {@code sendInvitations} receives an email-only recipient. Email delivery is not
 * available yet, so the whole batch is rejected before any write.
 */
public class EmailInvitationsUnavailableException extends RuntimeException {

    public EmailInvitationsUnavailableException() {
        super("Email invitations are not available yet");
    }
}
