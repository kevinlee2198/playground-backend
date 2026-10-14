package com.wilton.playground.league.exception;

public class GroupArchivedException extends RuntimeException {

    private final Long groupId;

    public GroupArchivedException(Long groupId) {
        super("Group " + groupId + " is archived");
        this.groupId = groupId;
    }

    public Long getGroupId() {
        return groupId;
    }
}
