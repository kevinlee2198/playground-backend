package com.wilton.playground.league.shared.service;

import com.wilton.playground.common.shared.Action;

public record CommunityQuestion(Long communityId, Action action) {

    public CommunityQuestion {
        if (action != Action.UPDATE && action != Action.LEAVE && action != Action.ADD_MEMBER) {
            throw new IllegalArgumentException("This action is not one of a league, group or organization");
        }
    }
}
