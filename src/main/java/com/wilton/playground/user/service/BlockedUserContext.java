package com.wilton.playground.user.service;

import com.wilton.playground.user.domain.Friendship;
import com.wilton.playground.user.domain.FriendshipStatus;
import com.wilton.playground.user.repository.FriendshipRepository;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;

public class BlockedUserContext {
    private static final int PAGE_SIZE = 100;
    private static final BlockedUserContext EMPTY = new BlockedUserContext();

    private final String principalId;
    private final FriendshipRepository friendshipRepository;
    private volatile Set<String> blockedUserIds;

    public BlockedUserContext(String principalId, FriendshipRepository friendshipRepository) {
        this.principalId = principalId;
        this.friendshipRepository = friendshipRepository;
    }

    private BlockedUserContext() {
        this.principalId = null;
        this.friendshipRepository = null;
        this.blockedUserIds = Set.of();
    }

    /**
     * Returns an empty context that reports no blocked users. Used for anonymous requests
     * where no principal is available.
     */
    public static BlockedUserContext empty() {
        return EMPTY;
    }

    /**
     * Returns the given context if non-null, otherwise returns {@link #empty()}.
     */
    public static BlockedUserContext orEmpty(BlockedUserContext blockedUserContext) {
        return blockedUserContext != null ? blockedUserContext : EMPTY;
    }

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

    public boolean isBlocked(String userId) {
        return getBlockedUserIds().contains(userId);
    }

    private Set<String> loadBlockedUserIds() {
        Set<String> ids = new HashSet<>();
        ScrollPosition position = ScrollPosition.keyset();
        boolean hasMore = true;

        while (hasMore) {
            Window<Friendship> window =
                    friendshipRepository.findByRequesterIdAndFriendshipStatusOrAddresseeIdAndFriendshipStatus(
                            principalId,
                            FriendshipStatus.BLOCKED,
                            principalId,
                            FriendshipStatus.BLOCKED,
                            position,
                            Limit.of(PAGE_SIZE),
                            Sort.by("id"));

            window.forEach(f -> {
                String otherUserId = f.getRequester().getId().equals(principalId)
                        ? f.getAddressee().getId()
                        : f.getRequester().getId();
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
