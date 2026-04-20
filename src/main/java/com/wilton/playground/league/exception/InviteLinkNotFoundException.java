package com.wilton.playground.league.exception;

/**
 * Thrown when an invite-link lookup by id or token does not resolve to a row.
 */
public class InviteLinkNotFoundException extends RuntimeException {

    public InviteLinkNotFoundException(String message) {
        super(message);
    }

    public static InviteLinkNotFoundException byId(Long linkId) {
        return new InviteLinkNotFoundException("InviteLink " + linkId + " not found");
    }

    public static InviteLinkNotFoundException byToken() {
        return new InviteLinkNotFoundException("InviteLink not found for token");
    }
}
