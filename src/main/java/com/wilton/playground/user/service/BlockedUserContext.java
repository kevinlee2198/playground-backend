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
import org.springframework.stereotype.Component;
import org.springframework.web.context.annotation.RequestScope;

@Component
@RequestScope
public class BlockedUserContext {
    private static final int PAGE_SIZE = 100;

    private final FriendshipRepository friendshipRepository;
    private Set<String> blockedUserIds;
    private String cachedPrincipalId;

    public BlockedUserContext(FriendshipRepository friendshipRepository) {
        this.friendshipRepository = friendshipRepository;
    }

    public Set<String> getBlockedUserIds(String principalId) {
        if (blockedUserIds == null) {
            this.cachedPrincipalId = principalId;
            blockedUserIds = loadBlockedUserIds(principalId);
        } else if (!principalId.equals(this.cachedPrincipalId)) {
            throw new IllegalStateException("BlockedUserContext already loaded for principal " + cachedPrincipalId);
        }
        return blockedUserIds;
    }

    public boolean isBlocked(String principalId, String userId) {
        return getBlockedUserIds(principalId).contains(userId);
    }

    private Set<String> loadBlockedUserIds(String principalId) {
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
