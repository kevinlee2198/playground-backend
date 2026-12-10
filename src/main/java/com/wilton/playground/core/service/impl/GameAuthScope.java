package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameAuthRow;

record GameAuthScope(
        Long gameId, GameStatus status, GameVisibility visibility, Long leagueId, Long groupId, boolean recorded) {

    static GameAuthScope of(Game game) {
        return new GameAuthScope(
                game.getId(),
                game.getGameStatus(),
                game.getVisibility(),
                game.getLeagueId(),
                game.getGroupId(),
                game.isRecorded());
    }

    boolean standalone() {
        return leagueId == null && groupId == null;
    }

    static GameAuthScope of(GameAuthRow row) {
        return new GameAuthScope(
                row.getId(),
                row.getGameStatus(),
                row.getVisibility(),
                row.getLeagueId(),
                row.getGroupId(),
                row.getResultRecordedAt() != null);
    }
}
