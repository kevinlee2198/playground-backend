package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.service.dto.ShownGameChange;
import com.wilton.playground.core.service.dto.WaitingScore;
import java.util.Collection;
import java.util.Map;
import org.springframework.data.domain.Window;

/** What only some viewers of a game read of its result. */
public interface GameResultReads {

    /** By game. A game is left out when no score waits in it, and when the viewer may not see that one does. */
    Map<Long, WaitingScore> waitingScores(Collection<Long> gameIds, PlaygroundPrincipal viewer);

    /** Null when the viewer may not read the history of the game. */
    Window<ShownGameChange> changes(
            Long gameId, Scrollable scrollable, PlaygroundPrincipal viewer, BlockedUserContext viewersBlocks);
}
