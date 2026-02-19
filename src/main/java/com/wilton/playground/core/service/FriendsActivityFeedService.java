package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.dto.ViewerFriendPlayersResult;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Window;

public interface FriendsActivityFeedService {
    Window<Game> getFriendsActivityFeed(Scrollable scrollable, PlaygroundPrincipal principal);

    /**
     * For a batch of game IDs, find which of the current user's accepted friends
     * are participants. Returns a map of game ID → ViewerFriendPlayersResult
     * containing up to 10 Player entities and the true total count.
     * Games with no friend participants are absent from the map.
     */
    Map<Long, ViewerFriendPlayersResult> findViewerFriendPlayersForGames(
            List<Long> gameIds, PlaygroundPrincipal principal);
}
