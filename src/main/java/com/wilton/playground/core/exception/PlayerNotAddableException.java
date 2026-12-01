package com.wilton.playground.core.exception;

import java.util.Collection;
import java.util.List;

/**
 * The caller may not add these accounts to this game. Deliberately carries no reason, so nothing built from it can say
 * why, or who blocks whom.
 */
public class PlayerNotAddableException extends RuntimeException {

    private final List<Long> userIds;

    public PlayerNotAddableException(Collection<Long> userIds) {
        super("These accounts can't be added to this game.");
        this.userIds = userIds.stream().sorted().toList();
    }

    /** The refused accounts, ascending by id. */
    public List<Long> getUserIds() {
        return userIds;
    }
}
