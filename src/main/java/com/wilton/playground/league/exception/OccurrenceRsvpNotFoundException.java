package com.wilton.playground.league.exception;

import java.time.LocalDate;

/** The caller has no YES or WAITLIST RSVP on the occurrence to withdraw. */
public class OccurrenceRsvpNotFoundException extends RuntimeException {

    private final Long seriesId;
    private final LocalDate occurrenceDate;

    public OccurrenceRsvpNotFoundException(Long seriesId, LocalDate occurrenceDate) {
        super("No YES or WAITLIST RSVP on " + occurrenceDate + " for GameSeries " + seriesId);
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
