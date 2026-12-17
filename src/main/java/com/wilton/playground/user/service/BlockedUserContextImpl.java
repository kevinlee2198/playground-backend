package com.wilton.playground.user.service;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.user.repository.UserBlockRepository;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

public class BlockedUserContextImpl implements BlockedUserContext {

    private final Long principalId;
    private final UserBlockRepository userBlockRepository;
    private final AtomicReference<Set<Long>> blockedUserIds = new AtomicReference<>();

    public BlockedUserContextImpl(Long principalId, UserBlockRepository userBlockRepository) {
        this.principalId = principalId;
        this.userBlockRepository = userBlockRepository;
    }

    @Override
    public Set<Long> getBlockedUserIds() {
        Set<Long> ids = blockedUserIds.get();
        if (ids != null) {
            return ids;
        }
        Set<Long> loaded = Set.copyOf(userBlockRepository.findCounterpartIdsOf(principalId));
        return blockedUserIds.compareAndSet(null, loaded) ? loaded : blockedUserIds.get();
    }

    @Override
    public boolean isBlocked(Long userId) {
        return getBlockedUserIds().contains(userId);
    }
}
