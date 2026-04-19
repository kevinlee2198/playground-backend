package com.wilton.playground.league.exception;

public class GroupArchivedException extends RuntimeException {

    public GroupArchivedException(Long groupId) {
        super("Group " + groupId + " is archived");
    }
}
