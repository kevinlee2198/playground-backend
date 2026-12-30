package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameOrigin;
import java.util.EnumSet;
import java.util.Set;

final class GameVisibilityChoices {

    private GameVisibilityChoices() {}

    static void requireAllowed(Game game, GameVisibility visibility) {
        if (!allowedFor(game).contains(visibility)) {
            throw new InputNotAcceptedException();
        }
    }

    private static Set<GameVisibility> allowedFor(Game game) {
        boolean belongsToNothing = game.getSeasonId() == null && game.getGroupId() == null;
        return belongsToNothing && game.getOrigin() == GameOrigin.PLANNED
                ? EnumSet.allOf(GameVisibility.class)
                : EnumSet.of(GameVisibility.PUBLIC, GameVisibility.PRIVATE);
    }
}
