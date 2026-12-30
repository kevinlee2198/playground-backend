package com.wilton.playground.core.service;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.ReportedThing;
import java.util.Optional;

/**
 * Share-locks what a person reports until the caller's transaction ends. The answer is empty, for both alike, if it is
 * gone or the reader may not see it. The token is that of the link by which the reader opened the game, or null.
 */
public interface ReportableGames {

    /**
     * The game with the texts that people typed in and its place as this reader sees it. The owner answers for it. Asks
     * who may read the game, and no block, which hides no game from who opens it. Guests' names are given also where
     * the reader is shown none.
     */
    Optional<ReportedThing> lockGameForReport(Long gameId, String shareToken, PlaygroundPrincipal reader);

    /**
     * The picture, video or link in a game. Who added it answers for it. Asks who may read the game and whether who
     * added it is in a block with the reader.
     */
    Optional<ReportedThing> lockMediaForReport(
            Long gameMediaId, String shareToken, PlaygroundPrincipal reader, BlockedUserContext readersBlocks);
}
