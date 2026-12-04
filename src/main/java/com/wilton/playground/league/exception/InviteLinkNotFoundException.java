package com.wilton.playground.league.exception;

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
