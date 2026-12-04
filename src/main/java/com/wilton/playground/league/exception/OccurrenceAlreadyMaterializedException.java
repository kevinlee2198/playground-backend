package com.wilton.playground.league.exception;

import java.time.LocalDate;

public class OccurrenceAlreadyMaterializedException extends RuntimeException {

    private final Long seriesId;
    private final LocalDate occurrenceDate;

    public OccurrenceAlreadyMaterializedException(Long seriesId, LocalDate occurrenceDate) {
        super("Occurrence on " + occurrenceDate + " for GameSeries " + seriesId + " is already materialized");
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
