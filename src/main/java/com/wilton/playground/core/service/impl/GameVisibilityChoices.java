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
        if (game.getSeasonId() != null) {
            return EnumSet.of(GameVisibility.PUBLIC, GameVisibility.PRIVATE);
        }
        if (game.getOrigin() == GameOrigin.LOGGED) {
            return EnumSet.of(GameVisibility.LINK, GameVisibility.PRIVATE);
        }
        return game.getGroupId() == null
                ? EnumSet.allOf(GameVisibility.class)
                : EnumSet.of(GameVisibility.PUBLIC, GameVisibility.LINK, GameVisibility.PRIVATE);
    }
}
