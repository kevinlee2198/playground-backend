package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;

public class SeasonNotFoundException extends RefusedException {

    public SeasonNotFoundException(Long id) {
        super("Season " + id + " not found");
    }
}
