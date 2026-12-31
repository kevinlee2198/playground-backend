package com.wilton.playground.league.exception;

import java.time.LocalDate;

public class DateHasItsGameException extends RuntimeException {

    private final Long seriesId;
    private final LocalDate date;

    public DateHasItsGameException(Long seriesId, LocalDate date) {
        super("GameSeries " + seriesId + " has its game on " + date + " already");
        this.seriesId = seriesId;
        this.date = date;
    }

    public Long getSeriesId() {
        return seriesId;
    }

    public LocalDate getDate() {
        return date;
    }
}
