package com.wilton.playground.core.exception;

import java.util.Collection;
import java.util.List;

public class PlayerNotAddableException extends RuntimeException {

    private final List<Long> userIds;

    public PlayerNotAddableException(Collection<Long> userIds) {
        super("These accounts can't be added to this game.");
        this.userIds = userIds.stream().sorted().toList();
    }

    public List<Long> getUserIds() {
        return userIds;
    }
}
