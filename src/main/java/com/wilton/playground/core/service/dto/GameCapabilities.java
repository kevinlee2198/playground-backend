package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;

public record GameCapabilities(
        Long gameId,
        Long leagueId,
        Long groupId,
        GameStatus gameStatus,
        boolean readable,
        boolean update,
        boolean delete,
        boolean start,
        boolean end,
        boolean cancel,
        boolean finalizeResults,
        boolean unfinalizeResults,
        boolean manageEditors,
        boolean invite,
        boolean enterStats,
        boolean enterOwnStats,
        boolean join,
        boolean leave,
        boolean addParticipants,
        boolean addMedia,
        boolean moderateMedia) {

    public static GameCapabilities none(Game game) {
        return new GameCapabilities(
                game.getId(),
                game.getLeagueId(),
                game.getGroupId(),
                game.getGameStatus(),
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                false);
    }
}
