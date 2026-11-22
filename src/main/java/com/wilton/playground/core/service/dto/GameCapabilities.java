package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;

/**
 * What the viewer may do to one game, computed by {@code GameCapabilityService}. {@code leagueId},
 * {@code groupId}, {@code gameStatus} and {@code readable} are carried for the league capability flags
 * and are not exposed to clients. {@code readable} is the viewer's {@code game:read} verdict; when it is
 * false every flag is false.
 */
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

    /** Every capability false: the viewer is anonymous or cannot read the game. */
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
