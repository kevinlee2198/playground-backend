package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;

public class GroupArchivedException extends RefusedException {

    public GroupArchivedException(Long groupId) {
        super("Group " + groupId + " is archived");
    }
}
