package com.wilton.playground.league.exception;

public class GroupNotFoundException extends RuntimeException {

    public GroupNotFoundException(Long id) {
        super("Group " + id + " not found");
    }
}
