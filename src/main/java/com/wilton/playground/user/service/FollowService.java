package com.wilton.playground.user.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.user.domain.Follow;
import com.wilton.playground.user.domain.FollowRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.domain.UserBlock;
import com.wilton.playground.user.service.dto.UnfollowResult;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface FollowService {

    sealed interface FollowUserResult {
        record InstantFollow(Follow follow) implements FollowUserResult {}

        record RequestSent(FollowRequest followRequest) implements FollowUserResult {}

        record RequestAlreadyExists(FollowRequest followRequest) implements FollowUserResult {}
    }

    FollowUserResult followUser(Long targetUserId, PlaygroundPrincipal principal);

    Optional<UnfollowResult> unfollowUser(Long targetUserId, PlaygroundPrincipal principal);

    Optional<Follow> removeFollower(Long followerUserId, PlaygroundPrincipal principal);

    Window<Follow> getFollowers(Long userId, Scrollable scrollable, BlockedUserContext blockedUserContext);

    Window<Follow> getFollowing(Long userId, Scrollable scrollable, BlockedUserContext blockedUserContext);

    Window<PlaygroundUser> getMutualFollows(Scrollable scrollable, PlaygroundPrincipal principal);

    Window<UserBlock> getBlockedUsers(Scrollable scrollable, PlaygroundPrincipal principal);

    long countFollowers(Long userId);

    long countFollowing(Long userId);

    Map<Long, Long> batchCountFollowers(Set<Long> userIds);

    Map<Long, Long> batchCountFollowing(Set<Long> userIds);

    boolean isFollowing(Long followerId, Long followingId);

    /** Batch check: does viewer follow these users? Returns set of user IDs the viewer follows. */
    Set<Long> filterFollowing(Long viewerId, Set<Long> userIds);

    /** Batch check: do these users follow the viewer? Returns set of user IDs that follow the viewer. */
    Set<Long> filterFollowers(Long viewerId, Set<Long> userIds);

    /** Check if two users mutually follow each other. */
    boolean areMutualFollows(Long userId1, Long userId2);

    UserBlock blockUser(Long targetUserId, PlaygroundPrincipal principal);

    void unblockUser(Long targetUserId, PlaygroundPrincipal principal);

    /** Check if either user has blocked the other. */
    boolean isEitherUserBlocked(Long userId1, Long userId2);

    /**
     * Every member of userIds that has a block, in either direction, with a different id that is a member of
     * otherUserIds. An id present in both collections counts on both sides. Empty input on either side returns an
     * empty set without a query.
     */
    Set<Long> blockedAmong(Collection<Long> userIds, Collection<Long> otherUserIds);
}
