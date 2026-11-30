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

    /** Result of followUser — either an instant follow or a pending request. */
    sealed interface FollowUserResult {
        record InstantFollow(Follow follow) implements FollowUserResult {}

        record RequestSent(FollowRequest followRequest) implements FollowUserResult {}

        record RequestAlreadyExists(FollowRequest followRequest) implements FollowUserResult {}
    }

    /** Follow a user. Routes to instant follow (PUBLIC) or request (PRIVATE). */
    FollowUserResult followUser(Long targetUserId, PlaygroundPrincipal principal);

    /**
     * Unfollow a user. Returns an UnfollowResult containing the deleted follow
     * and whether this broke a mutual follow, or empty if not following.
     */
    Optional<UnfollowResult> unfollowUser(Long targetUserId, PlaygroundPrincipal principal);

    /** Remove a follower (the caller is the one being followed). */
    Optional<Follow> removeFollower(Long followerUserId, PlaygroundPrincipal principal);

    /** Get followers of a user (paginated). Filters out blocked users. */
    Window<Follow> getFollowers(Long userId, Scrollable scrollable, BlockedUserContext blockedUserContext);

    /** Get users that a user follows (paginated). Filters out blocked users. */
    Window<Follow> getFollowing(Long userId, Scrollable scrollable, BlockedUserContext blockedUserContext);

    /** Get mutual follows for the principal (paginated). For chat selector. */
    Window<PlaygroundUser> getMutualFollows(Scrollable scrollable, PlaygroundPrincipal principal);

    /** Get users the principal has blocked (paginated). For blocked users settings page. */
    Window<UserBlock> getBlockedUsers(Scrollable scrollable, PlaygroundPrincipal principal);

    /** Count followers of a user. */
    long countFollowers(Long userId);

    /** Count users that a user follows. */
    long countFollowing(Long userId);

    /** Batch count followers for multiple users. Returns map of userId -> count. */
    Map<Long, Long> batchCountFollowers(Set<Long> userIds);

    /** Batch count following for multiple users. Returns map of userId -> count. */
    Map<Long, Long> batchCountFollowing(Set<Long> userIds);

    /** Check if follower follows following. */
    boolean isFollowing(Long followerId, Long followingId);

    /** Batch check: does viewer follow these users? Returns set of user IDs the viewer follows. */
    Set<Long> filterFollowing(Long viewerId, Set<Long> userIds);

    /** Batch check: do these users follow the viewer? Returns set of user IDs that follow the viewer. */
    Set<Long> filterFollowers(Long viewerId, Set<Long> userIds);

    /** Check if two users mutually follow each other. */
    boolean areMutualFollows(Long userId1, Long userId2);

    /** Block a user. Removes any follows in both directions. */
    UserBlock blockUser(Long targetUserId, PlaygroundPrincipal principal);

    /** Unblock a user. */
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
