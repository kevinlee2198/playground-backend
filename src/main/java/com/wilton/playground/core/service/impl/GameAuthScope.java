package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameAuthRow;
import com.wilton.playground.core.security.ShareTokens;

record GameAuthScope(
        Long gameId, GameVisibility audience, Long leagueId, Long groupId, boolean recorded, boolean linkAccess) {

    static GameAuthScope of(Game game, String token) {
        return new GameAuthScope(
                game.getId(),
                game.getAudience(),
                game.getLeagueId(),
                game.getGroupId(),
                game.isRecorded(),
                ShareTokens.matches(game.getShareToken(), token));
    }

    static GameAuthScope of(GameAuthRow row, String token) {
        return new GameAuthScope(
                row.getId(),
                row.getAudience(),
                row.getLeagueId(),
                row.getGroupId(),
                row.getResultRecordedAt() != null,
                ShareTokens.matches(row.getShareToken(), token));
    }
}
