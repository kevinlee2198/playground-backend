package com.wilton.playground.league.exception;

public class InsufficientOrganizationRoleException extends RuntimeException {

    public InsufficientOrganizationRoleException(Long organizationId, String requiredRole) {
        super("Insufficient role on Organization " + organizationId + ": requires " + requiredRole);
    }
}
