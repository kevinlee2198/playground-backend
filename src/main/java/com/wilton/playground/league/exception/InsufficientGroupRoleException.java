package com.wilton.playground.league.exception;

public class InsufficientGroupRoleException extends RuntimeException {

    public InsufficientGroupRoleException(Long groupId, String requiredRole) {
        super("Insufficient role on Group " + groupId + ": requires " + requiredRole);
    }
}
