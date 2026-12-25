package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.RefusedException;
import java.util.Collection;
import java.util.List;

public class PlayerLeftGameException extends RefusedException {

    private final List<Long> userIds;

    public PlayerLeftGameException(Collection<Long> userIds) {
        super("These accounts removed themselves from this game.");
        this.userIds = userIds.stream().sorted().toList();
    }

    public List<Long> getUserIds() {
        return userIds;
    }
}
