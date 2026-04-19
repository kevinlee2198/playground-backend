package com.wilton.playground.league.exception;

public class LastAdminException extends RuntimeException {

    public LastAdminException(String resource, Long resourceId) {
        super("Cannot perform action: " + resource + " " + resourceId + " has no other admin");
    }
}
