package com.wilton.playground.league.exception;

/** Thrown when updating or materializing an occurrence of a series that has already ENDED. */
public class GameSeriesEndedException extends RuntimeException {

    private final Long seriesId;

    public GameSeriesEndedException(Long seriesId) {
        super("GameSeries " + seriesId + " has ended");
        this.seriesId = seriesId;
    }

    public Long getSeriesId() {
        return seriesId;
    }
}
