package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;

public class GroupNotFoundException extends RefusedException {

    public GroupNotFoundException(Long id) {
        super("Group " + id + " not found");
    }
}
