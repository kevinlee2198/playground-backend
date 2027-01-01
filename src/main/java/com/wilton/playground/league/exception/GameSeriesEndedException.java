package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;

public class GameSeriesEndedException extends RefusedException {

    public GameSeriesEndedException(Long seriesId) {
        super("GameSeries " + seriesId + " has ended");
    }
}
