package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;

public class InsufficientGroupRoleException extends RefusedException {

    public InsufficientGroupRoleException(Long groupId, String requiredRole) {
        super("Insufficient role on Group " + groupId + ": requires " + requiredRole);
    }
}
