package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;

public class GameSeriesNotFoundException extends RefusedException {

    private final Long seriesId;

    public GameSeriesNotFoundException(Long id) {
        super("GameSeries " + id + " not found");
        this.seriesId = id;
    }

    public Long getSeriesId() {
        return seriesId;
    }
}
