package com.wilton.playground.league.exception;

public class InsufficientGroupRoleException extends RuntimeException {

    private final Long groupId;

    public InsufficientGroupRoleException(Long groupId, String requiredRole) {
        super("Insufficient role on Group " + groupId + ": requires " + requiredRole);
        this.groupId = groupId;
    }

    public Long getGroupId() {
        return groupId;
    }
}
