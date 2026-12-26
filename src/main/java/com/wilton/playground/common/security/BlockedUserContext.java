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
         * The blocks of {@code principal}, loaded on first use. Every call gives the same instance, also in a transaction
         * that can write, until {@link PlaygroundPrincipal#attributes} is cleared. An anonymous principal has none.
         */
        BlockedUserContext forPrincipal(PlaygroundPrincipal principal);
    }
}
