package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import java.util.Map;
import java.util.Set;

public interface GameActions {

    /**
     * The caller has checked that {@code principal} may read the games. Whoever reads a game for anyone with the link
     * counts here as holding its link.
     */
    Map<GameQuestion, Boolean> can(Set<GameQuestion> questions, PlaygroundPrincipal principal);

    void require(Set<GameQuestion> anyOf, LockedGame lockedGame, PlaygroundPrincipal principal);

    /** For an act that the game's link opens. The token is null for a caller who gave none. */
    void requireWithLink(Set<GameQuestion> anyOf, LockedGame lockedGame, String token, PlaygroundPrincipal principal);

    /** For a save of statistics, which holds only a share lock on the game. Everything else takes a LockedGame. */
    void require(Set<GameQuestion> anyOf, Game game, GameParentLock parentLock, PlaygroundPrincipal principal);

    void require(GameQuestion question, Game game, PlaygroundPrincipal principal);
}
