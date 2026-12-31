package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;

public class InsufficientGroupRoleException extends RefusedException {

    private final Long groupId;

    public InsufficientGroupRoleException(Long groupId, String requiredRole) {
        super("Insufficient role on Group " + groupId + ": requires " + requiredRole);
        this.groupId = groupId;
    }

    public Long getGroupId() {
        return groupId;
    }
}
