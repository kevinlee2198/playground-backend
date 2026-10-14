package com.wilton.playground.league.exception;

import java.time.LocalDate;

/** Withdrawal is a post-materialization action; before that, RSVPs are edited with upsert/remove. */
public class OccurrenceNotMaterializedException extends RuntimeException {

    private final Long seriesId;
    private final LocalDate occurrenceDate;

    public OccurrenceNotMaterializedException(Long seriesId, LocalDate occurrenceDate) {
        super("Occurrence on " + occurrenceDate + " for GameSeries " + seriesId + " is not materialized");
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
