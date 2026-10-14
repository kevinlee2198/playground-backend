package com.wilton.playground.league.exception;

import java.time.LocalDate;

/**
 * Thrown when materializing an occurrence outside {@code [earliest, latest]} — today ± the
 * materialization window in the group's timezone (PR 9 spec §3.3).
 */
public class OccurrenceOutsideMaterializationWindowException extends RuntimeException {

    private final Long seriesId;
    private final LocalDate occurrenceDate;
    private final LocalDate earliest;
    private final LocalDate latest;

    public OccurrenceOutsideMaterializationWindowException(
            Long seriesId, LocalDate occurrenceDate, LocalDate earliest, LocalDate latest) {
        super("Occurrence " + occurrenceDate + " of GameSeries " + seriesId + " is outside the materialization window ["
                + earliest + ", " + latest + "]");
        this.seriesId = seriesId;
        this.occurrenceDate = occurrenceDate;
        this.earliest = earliest;
        this.latest = latest;
    }

    public Long getSeriesId() {
        return seriesId;
    }

    public LocalDate getOccurrenceDate() {
        return occurrenceDate;
    }

    public LocalDate getEarliest() {
        return earliest;
    }

    public LocalDate getLatest() {
        return latest;
    }
}
