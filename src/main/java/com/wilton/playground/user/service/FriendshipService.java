package com.wilton.playground.user.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.FriendshipFilterInput;
import com.wilton.playground.user.domain.Friendship;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface FriendshipService {
    /**
     * Get friendships for the principal with optional filtering
     * @param filter optional filter for friendship status and direction
     * @param scrollable scroll information
     * @param principal the user to get friendships for
     * @return friendships matching the filter criteria
     */
    Window<Friendship> getFriendships(
            FriendshipFilterInput filter, Scrollable scrollable, PlaygroundPrincipal principal);

    /**
     * Send a friend request to another user
     * @param addresseeId the user to send the friend request to
     * @param principal the current logged in user
     * @return the friendship relationship
     */
    Friendship friend(String addresseeId, PlaygroundPrincipal principal);

    /**
     * Accept a friend request from the request as the current logged in user
     * @param requesterId the user who originally sent the friend request
     * @param principal the current logged in user
     * @return the friendship relationship
     */
    Friendship acceptFriendRequest(String requesterId, PlaygroundPrincipal principal);

    /**
     * Decline a friend request from the request as the current logged in user
     * @param requesterId the user who originally sent the friend request
     * @param principal the current logged in user
     * @return the friendship relationship
     */
    Friendship declineFriendRequest(String requesterId, PlaygroundPrincipal principal);

    /**
     * Unfriend a user. Deletes the record in the DB
     * @param addresseeId the user that the principal is trying to unfriend
     * @param principal the current logged in user
     * @return the friendship relationship if found
     */
    Optional<Friendship> unfriend(String addresseeId, PlaygroundPrincipal principal);

    /**
     * Block a user for the principal
     * @param userId the user that the principal is trying to block
     * @param principal the current logged in user
     * @return the friendship relationship
     */
    Friendship blockUser(String userId, PlaygroundPrincipal principal);

    /**
     * Cancel a pending friend request sent by the principal to the addressee.
     * Validates that the principal is the requester and the request is PENDING.
     * @param addresseeId the user to whom the pending request was sent
     * @param principal the current logged-in user (must be the requester)
     * @return the updated friendship relationship
     * @throws com.wilton.playground.common.exception.ResourceNotFoundException if no pending request exists from principal to addresseeId
     * @throws org.springframework.security.access.AccessDeniedException if principal is not the requester
     */
    Friendship cancelFriendRequest(String addresseeId, PlaygroundPrincipal principal);

    /**
     * Unblock a user that the principal has previously blocked.
     * Validates that the principal was the one who initiated the block.
     * @param blockedUserId the user to unblock
     * @param principal the current logged-in user (must be the blocker)
     * @return the friendship relationship after unblocking, or empty if the record was deleted
     * @throws com.wilton.playground.common.exception.ResourceNotFoundException if no BLOCKED record exists with principal as requester
     * @throws org.springframework.security.access.AccessDeniedException if principal is not the blocker
     */
    Optional<Friendship> unblockUser(String blockedUserId, PlaygroundPrincipal principal);

    /**
     * Check whether either user has blocked the other.
     * @param userId1 first user
     * @param userId2 second user
     * @return true if a BLOCKED record exists in either direction
     */
    boolean isEitherUserBlocked(String userId1, String userId2);

    /**
     * Get friendship relationships for the principal
     * @param userIds other users to get the friendship relationships for
     * @param scrollable scroll information
     * @param principal the user to get friends for
     * @return the friendship relationships
     */
    Window<Friendship> getFriendships(Set<String> userIds, Scrollable scrollable, PlaygroundPrincipal principal);
}
