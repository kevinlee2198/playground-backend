package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;

public class GameSeriesNotFoundException extends RefusedException {

    public GameSeriesNotFoundException(Long id) {
        super("GameSeries " + id + " not found");
    }
}
