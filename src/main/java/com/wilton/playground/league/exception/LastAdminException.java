package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;

public class LastAdminException extends RefusedException {

    public LastAdminException(String resource, Long resourceId) {
        super("Cannot perform action: " + resource + " " + resourceId + " has no other admin");
    }
}
