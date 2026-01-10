package com.wilton.playground.user.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.domain.Friendship;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface FriendshipService {
    Window<PlaygroundUser> getFriends(Scrollable scrollable, PlaygroundPrincipal principal);

    Friendship friend(String addresseeId, PlaygroundPrincipal principal);

    Friendship acceptFriendRequest(String requesterId, PlaygroundPrincipal principal);

    Friendship declineFriendRequest(String requesterId, PlaygroundPrincipal principal);

    Optional<Friendship> unfriend(String addresseeId, PlaygroundPrincipal principal);

    Window<Friendship> getFriendships(Set<String> userIds, Scrollable scrollable, PlaygroundPrincipal principal);
}
