package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameAuthRow;

record GameAuthScope(
        Long gameId,
        GameStatus status,
        GameVisibility audience,
        Long leagueId,
        Long groupId,
        boolean recorded,
        boolean linkAccess) {

    static GameAuthScope of(Game game) {
        return of(game, false);
    }

    static GameAuthScope of(Game game, boolean linkAccess) {
        return new GameAuthScope(
                game.getId(),
                game.getGameStatus(),
                game.getAudience(),
                game.getLeagueId(),
                game.getGroupId(),
                game.isRecorded(),
                linkAccess);
    }

    static GameAuthScope of(GameAuthRow row, boolean linkAccess) {
        return new GameAuthScope(
                row.getId(),
                row.getGameStatus(),
                row.getAudience(),
                row.getLeagueId(),
                row.getGroupId(),
                row.getResultRecordedAt() != null,
                linkAccess);
    }
}
