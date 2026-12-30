package com.wilton.playground.league.shared.service;

import com.wilton.playground.common.shared.Action;
import com.wilton.playground.league.shared.domain.CommunityKind;

public record CommunityQuestion(CommunityKind kind, Long id, Action action) {

    public CommunityQuestion {
        if (action != Action.UPDATE && action != Action.LEAVE) {
            throw new IllegalArgumentException("This action is not one of a league, group or organization");
        }
    }
}
