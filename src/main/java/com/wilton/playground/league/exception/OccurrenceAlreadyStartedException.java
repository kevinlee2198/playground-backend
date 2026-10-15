package com.wilton.playground.league.exception;

import java.time.Instant;
import java.time.LocalDate;

/** RSVP writes (upsert, remove, withdraw) close once the occurrence has started (PR 10 spec §3.7). */
public class OccurrenceAlreadyStartedException extends RuntimeException {

    private final Long seriesId;
    private final LocalDate occurrenceDate;
    private final Instant startInstant;

    public OccurrenceAlreadyStartedException(Long seriesId, LocalDate occurrenceDate, Instant startInstant) {
        super("Occurrence on " + occurrenceDate + " for GameSeries " + seriesId + " started at " + startInstant);
        this.seriesId = seriesId;
        this.occurrenceDate = occurrenceDate;
        this.startInstant = startInstant;
    }

    public Long getSeriesId() {
        return seriesId;
    }

    public LocalDate getOccurrenceDate() {
        return occurrenceDate;
    }

    public Instant getStartInstant() {
        return startInstant;
    }
}
