package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import java.util.Map;
import java.util.Set;

public interface GameActions {

    Map<GameQuestion, Boolean> can(Set<GameQuestion> questions, PlaygroundPrincipal principal);

    void require(Set<GameQuestion> anyOf, LockedGame lockedGame, PlaygroundPrincipal principal);

    boolean requirePermissionAndAskIfPossible(
            GameQuestion question, LockedGame lockedGame, PlaygroundPrincipal principal);

    void requireWithLink(Set<GameQuestion> anyOf, LockedGame lockedGame, String token, PlaygroundPrincipal principal);

    /**
     * Refuses unless the answer to every question is yes. For a save of statistics, which holds only a share lock on the
     * game. Everything else takes a LockedGame.
     */
    void requireEach(Set<GameQuestion> questions, Game game, GameParentLock parentLock, PlaygroundPrincipal principal);

    void require(GameQuestion question, Game game, PlaygroundPrincipal principal);

    /**
     * Refuses whoever has no right to report before they wait for the locks, and loads no game. It does not replace
     * the check on the locked game.
     */
    void requireReporterBeforeTheLock(Long gameId, PlaygroundPrincipal principal);
}
