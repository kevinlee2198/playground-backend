package com.wilton.playground.league.exception;

import java.time.LocalDate;

public class InvalidOccurrenceDateException extends RuntimeException {

    private final Long seriesId;
    private final LocalDate occurrenceDate;

    public InvalidOccurrenceDateException(Long seriesId, LocalDate occurrenceDate) {
        super(occurrenceDate + " is not an occurrence of GameSeries " + seriesId);
        this.seriesId = seriesId;
        this.occurrenceDate = occurrenceDate;
    }

    public Long getSeriesId() {
        return seriesId;
    }

    public LocalDate getOccurrenceDate() {
        return occurrenceDate;
    }
}
