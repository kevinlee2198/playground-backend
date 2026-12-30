package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.shared.Action;

public record SeasonQuestion(Long seasonId, Action action) {

    public SeasonQuestion {
        if (action != Action.DELETE) {
            throw new IllegalArgumentException("This action is not one of a season");
        }
    }
}
