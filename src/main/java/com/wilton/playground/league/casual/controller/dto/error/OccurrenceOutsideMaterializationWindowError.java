package com.wilton.playground.league.casual.controller.dto.error;

import java.time.LocalDate;

public record OccurrenceOutsideMaterializationWindowError(
        String message, Long seriesId, LocalDate occurrenceDate, LocalDate earliest, LocalDate latest) {}
