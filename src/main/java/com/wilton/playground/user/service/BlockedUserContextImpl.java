package com.wilton.playground.user.service;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.user.domain.UserBlock;
import com.wilton.playground.user.repository.UserBlockRepository;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;

public class BlockedUserContextImpl implements BlockedUserContext {
    private static final int PAGE_SIZE = 100;

    private final String principalId;
    private final UserBlockRepository userBlockRepository;
    private volatile Set<String> blockedUserIds;

    public BlockedUserContextImpl(String principalId, UserBlockRepository userBlockRepository) {
        this.principalId = principalId;
        this.userBlockRepository = userBlockRepository;
    }

    @Override
    public Set<String> getBlockedUserIds() {
        Set<String> ids = blockedUserIds;
        if (ids != null) {
            return ids;
        }
        synchronized (this) {
            if (blockedUserIds == null) {
                blockedUserIds = loadBlockedUserIds();
            }
            return blockedUserIds;
        }
    }

    @Override
    public boolean isBlocked(String userId) {
        return getBlockedUserIds().contains(userId);
    }

    private Set<String> loadBlockedUserIds() {
        Set<String> ids = new HashSet<>();
        ScrollPosition position = ScrollPosition.keyset();
        boolean hasMore = true;

        while (hasMore) {
            Window<UserBlock> window = userBlockRepository.findByBlockerIdOrBlockedId(
                    principalId, principalId, position, Limit.of(PAGE_SIZE), Sort.by("id"));

            window.forEach(block -> {
                String otherUserId = block.getBlocker().getId().equals(principalId)
                        ? block.getBlocked().getId()
                        : block.getBlocker().getId();
                ids.add(otherUserId);
            });

            hasMore = window.hasNext();
            if (hasMore && !window.isEmpty()) {
                position = window.positionAt(window.size() - 1);
            }
        }

        return Collections.unmodifiableSet(ids);
    }
}
