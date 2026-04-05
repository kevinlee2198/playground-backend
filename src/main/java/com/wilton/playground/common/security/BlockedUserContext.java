package com.wilton.playground.common.security;

import java.util.Set;

/**
 * Represents the set of user IDs that the current principal has blocked (or that have blocked the
 * principal). Used to filter out content from blocked users throughout the application.
 */
public interface BlockedUserContext {

    Set<String> getBlockedUserIds();

    boolean isBlocked(String userId);

    /**
     * Returns an empty context that reports no blocked users. Used for anonymous requests
     * where no principal is available.
     */
    static BlockedUserContext empty() {
        return EmptyBlockedUserContext.INSTANCE;
    }

    static BlockedUserContext orEmpty(BlockedUserContext context) {
        return context != null ? context : empty();
    }

    /**
     * Factory for creating BlockedUserContext instances. Decouples consumers from the
     * concrete implementation class.
     */
    interface Factory {
        BlockedUserContext create(String principalId);
    }
}
