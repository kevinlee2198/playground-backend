package com.wilton.playground.league.exception;

import java.time.LocalDate;

public class OccurrenceSkippedException extends RuntimeException {

    private final Long seriesId;
    private final LocalDate occurrenceDate;

    public OccurrenceSkippedException(Long seriesId, LocalDate occurrenceDate) {
        super("Occurrence on " + occurrenceDate + " for GameSeries " + seriesId + " is skipped");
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
