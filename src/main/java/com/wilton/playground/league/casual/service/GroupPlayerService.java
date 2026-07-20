package com.wilton.playground.league.casual.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.domain.GroupPlayer;
import com.wilton.playground.league.casual.service.dto.CreateGroupPlaceholderPlayerRequest;
import com.wilton.playground.league.casual.service.dto.UpdateGroupPlaceholderPlayerRequest;
import com.wilton.playground.league.shared.domain.PlayerStatus;
import org.springframework.data.domain.Window;

public interface GroupPlayerService {

    GroupPlayer createPlaceholderPlayer(CreateGroupPlaceholderPlayerRequest request, PlaygroundPrincipal principal);

    GroupPlayer updatePlaceholderPlayer(UpdateGroupPlaceholderPlayerRequest request, PlaygroundPrincipal principal);

    /**
     * Hard-deletes a placeholder (no real user behind it). Unlike League there is no
     * roster-reference guard — nothing references {@code group_player} rows yet (RSVP lands in
     * PR 10). Real-user players must go through {@link #removeGroupPlayer} instead.
     */
    void deletePlaceholderPlayer(Long playerId, PlaygroundPrincipal principal);

    /** Idempotent soft-remove: sets {@code status = REMOVED}. */
    GroupPlayer removeGroupPlayer(Long playerId, PlaygroundPrincipal principal);

    /** Paginated player roster; {@code status} filters when non-null. */
    Window<GroupPlayer> findPlayers(Long groupId, PlayerStatus status, Scrollable scrollable);
}
