package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;

public class GroupArchivedException extends RefusedException {

    private final Long groupId;

    public GroupArchivedException(Long groupId) {
        super("Group " + groupId + " is archived");
        this.groupId = groupId;
    }

    public Long getGroupId() {
        return groupId;
    }
}
