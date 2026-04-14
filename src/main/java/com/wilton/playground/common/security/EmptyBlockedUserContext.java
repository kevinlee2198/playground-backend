package com.wilton.playground.common.security;

import java.util.Set;

final class EmptyBlockedUserContext implements BlockedUserContext {

    static final EmptyBlockedUserContext INSTANCE = new EmptyBlockedUserContext();

    private EmptyBlockedUserContext() {}

    @Override
    public Set<Long> getBlockedUserIds() {
        return Set.of();
    }

    @Override
    public boolean isBlocked(Long userId) {
        return false;
    }
}
