package com.wilton.playground.league.exception;

import java.time.LocalDate;

public class OccurrenceAlreadyMaterializedException extends RuntimeException {

    public OccurrenceAlreadyMaterializedException(Long seriesId, LocalDate occurrenceDate) {
        super("Occurrence on " + occurrenceDate + " for GameSeries " + seriesId + " is already materialized");
    }
}
