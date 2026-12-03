package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.dto.ViewerFollowingUsersResult;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Window;

public interface FollowingActivityFeedService {
    Window<Game> getFollowingActivityFeed(
            Scrollable scrollable, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext);

    /**
     * For a batch of game IDs, find which of the current user's followed users
     * are participants. Returns a map of game ID → ViewerFollowingUsersResult
     * containing up to 10 User entities.
     * Games with no followed participants are absent from the map.
     */
    Map<Long, ViewerFollowingUsersResult> findViewerFollowingUsersForGames(
            List<Long> gameIds, PlaygroundPrincipal principal);
}
