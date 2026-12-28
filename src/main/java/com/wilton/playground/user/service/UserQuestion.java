package com.wilton.playground.user.service;

import com.wilton.playground.common.shared.Action;
import java.util.Set;

public record UserQuestion(Long userId, Action action) {

    private static final Set<Action> ACTIONS_ON_A_USER = Set.of(Action.UPDATE, Action.SEND_MESSAGE);

    public UserQuestion {
        if (!ACTIONS_ON_A_USER.contains(action)) {
            throw new IllegalArgumentException("This action is not one of a user");
        }
    }
}
