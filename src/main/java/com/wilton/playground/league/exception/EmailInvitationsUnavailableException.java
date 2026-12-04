package com.wilton.playground.league.exception;

public class EmailInvitationsUnavailableException extends RuntimeException {

    public EmailInvitationsUnavailableException() {
        super("Email invitations are not available yet");
    }
}
