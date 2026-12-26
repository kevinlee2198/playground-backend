package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;

public class LeagueNotFoundException extends RefusedException {

    public LeagueNotFoundException(Long id) {
        super("League " + id + " not found");
    }
}
