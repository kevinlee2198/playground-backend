package com.wilton.playground.league.exception;

import java.time.LocalDate;

public class OccurrenceSkippedException extends RuntimeException {

    public OccurrenceSkippedException(Long seriesId, LocalDate occurrenceDate) {
        super("Occurrence on " + occurrenceDate + " for GameSeries " + seriesId + " is skipped");
    }
}
