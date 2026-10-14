package com.wilton.playground.league.exception;

public class GameSeriesNotFoundException extends RuntimeException {

    private final Long seriesId;

    public GameSeriesNotFoundException(Long id) {
        super("GameSeries " + id + " not found");
        this.seriesId = id;
    }

    public Long getSeriesId() {
        return seriesId;
    }
}
