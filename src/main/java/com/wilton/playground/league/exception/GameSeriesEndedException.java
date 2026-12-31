package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;

public class GameSeriesEndedException extends RefusedException {

    private final Long seriesId;

    public GameSeriesEndedException(Long seriesId) {
        super("GameSeries " + seriesId + " has ended");
        this.seriesId = seriesId;
    }

    public Long getSeriesId() {
        return seriesId;
    }
}
