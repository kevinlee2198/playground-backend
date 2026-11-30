package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.Game;

/**
 * The game state a roster resource's Cerbos attributes read: status, visibility and the league and group scope.
 * The fields are in the same order as {@code GameAuthRow}'s.
 */
record GameAuthScope(Long gameId, GameStatus status, GameVisibility visibility, Long leagueId, Long groupId) {

    static GameAuthScope of(Game game) {
        return new GameAuthScope(
                game.getId(), game.getGameStatus(), game.getVisibility(), game.getLeagueId(), game.getGroupId());
    }
}
