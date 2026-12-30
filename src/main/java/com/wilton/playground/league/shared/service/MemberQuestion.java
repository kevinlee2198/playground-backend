package com.wilton.playground.league.shared.service;

import com.wilton.playground.common.shared.Action;

public record MemberQuestion(Long memberId, Action action) {

    public MemberQuestion {
        if (action != Action.UPDATE && action != Action.REMOVE && action != Action.CHANGE_ROLE) {
            throw new IllegalArgumentException("This action is not one of a member");
        }
    }
}
