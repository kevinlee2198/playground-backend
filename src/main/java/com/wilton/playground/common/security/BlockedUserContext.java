package com.wilton.playground.common.security;

import java.util.Objects;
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
        return Objects.requireNonNullElse(context, empty());
    }

    interface Factory {
        BlockedUserContext create(Long principalId);
    }
}
