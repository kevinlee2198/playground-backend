package com.wilton.playground.core.repository;

import java.time.LocalDate;

public interface GameSourceDateRow {

    Long getSourceSeriesId();

    LocalDate getSourceOccurrenceDate();
}
