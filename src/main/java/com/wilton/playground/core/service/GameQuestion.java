package com.wilton.playground.core.service;

import com.wilton.playground.common.shared.Action;
import java.util.Set;

public record GameQuestion(Long gameId, Long teamInstanceId, Action action) {

    public static final Set<Action> ACTIONS_ON_A_GAME = Set.of(
            Action.UPDATE,
            Action.DELETE,
            Action.START,
            Action.END,
            Action.FINALIZE_RESULTS,
            Action.UNFINALIZE_RESULTS,
            Action.MANAGE_EDITORS,
            Action.INVITE,
            Action.ADD_PARTICIPANTS,
            Action.ADD_TEAM,
            Action.ENTER_STATS,
            Action.ENTER_OWN_STATS,
            Action.ADD_MEDIA,
            Action.MODERATE_MEDIA,
            Action.JOIN,
            Action.LEAVE);

    private static final Set<Action> ACTIONS_ON_A_TEAM = Set.of(Action.JOIN);

    public GameQuestion {
        if (!(teamInstanceId == null ? ACTIONS_ON_A_GAME : ACTIONS_ON_A_TEAM).contains(action)) {
            throw new IllegalArgumentException("This action is not one of a game, or not one of a team");
        }
    }

    public static GameQuestion ofGame(Long gameId, Action action) {
        return new GameQuestion(gameId, null, action);
    }

    public static GameQuestion ofTeam(Long gameId, Long teamInstanceId, Action action) {
        return new GameQuestion(gameId, teamInstanceId, action);
    }
}
