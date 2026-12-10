package com.wilton.playground.core.exception;

import java.util.Collection;
import java.util.List;

public class PlayerLeftGameException extends RuntimeException {

    private final List<Long> userIds;

    public PlayerLeftGameException(Collection<Long> userIds) {
        super("These accounts removed themselves from this game.");
        this.userIds = userIds.stream().sorted().toList();
    }

    public List<Long> getUserIds() {
        return userIds;
    }
}
