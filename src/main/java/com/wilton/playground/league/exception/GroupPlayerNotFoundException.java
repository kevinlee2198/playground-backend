package com.wilton.playground.league.exception;

public class GroupPlayerNotFoundException extends RuntimeException {

    public GroupPlayerNotFoundException(Long id) {
        super("GroupPlayer " + id + " not found");
    }
}
