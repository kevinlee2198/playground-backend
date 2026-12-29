package com.wilton.playground.league.shared.service;

import com.wilton.playground.common.shared.Action;

public record CommunityQuestion(Kind kind, Long id, Action action) {

    public enum Kind {
        LEAGUE,
        GROUP,
        ORGANIZATION
    }

    public CommunityQuestion {
        if (action != Action.UPDATE) {
            throw new IllegalArgumentException("This action is not one of a league, group or organization");
        }
    }
}
