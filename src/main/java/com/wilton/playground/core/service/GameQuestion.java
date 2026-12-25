package com.wilton.playground.core.service;

import com.wilton.playground.common.shared.Action;
import java.util.EnumSet;
import java.util.Set;

public record GameQuestion(Long gameId, Long teamInstanceId, Action action) {

    private static final Set<Action> ACTIONS_ON_A_TEAM = EnumSet.of(Action.JOIN);

    public GameQuestion {
        if (teamInstanceId != null && !ACTIONS_ON_A_TEAM.contains(action)) {
            throw new IllegalArgumentException("This action is not one of a team");
        }
    }

    public static GameQuestion ofGame(Long gameId, Action action) {
        return new GameQuestion(gameId, null, action);
    }

    public static GameQuestion ofTeam(Long gameId, Long teamInstanceId, Action action) {
        return new GameQuestion(gameId, teamInstanceId, action);
    }
}
