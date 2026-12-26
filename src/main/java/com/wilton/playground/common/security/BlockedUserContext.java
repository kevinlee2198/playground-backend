package com.wilton.playground.common.security;

import java.util.Set;

/**
 * Represents the set of user IDs that the current principal has blocked (or that have blocked the
 * principal). Used to filter out content from blocked users throughout the application.
 */
public interface BlockedUserContext {

    Set<Long> getBlockedUserIds();

    boolean isBlocked(Long userId);

    static BlockedUserContext empty() {
        return EmptyBlockedUserContext.INSTANCE;
    }

    static BlockedUserContext orEmpty(BlockedUserContext context) {
        return context != null ? context : empty();
    }

    interface Factory {
        /**
         * The blocks of {@code principal}: always the same instance for the same {@link PlaygroundPrincipal#attributes},
         * so that a request loads them once, on first use. An anonymous principal has none.
         */
        BlockedUserContext forPrincipal(PlaygroundPrincipal principal);
    }
}
