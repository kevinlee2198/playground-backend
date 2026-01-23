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
     * @param addresseeId the user that the principal is trying to block
     * @param principal the current logged in user
     * @return the friendship relationship
     */
    Friendship blockFriend(String addresseeId, PlaygroundPrincipal principal);

    /**
     * Get friendship relationships for the principal
     * @param userIds other users to get the friendship relationships for
     * @param scrollable scroll information
     * @param principal the user to get friends for
     * @return the friendship relationships
     */
    Window<Friendship> getFriendships(Set<String> userIds, Scrollable scrollable, PlaygroundPrincipal principal);
}
