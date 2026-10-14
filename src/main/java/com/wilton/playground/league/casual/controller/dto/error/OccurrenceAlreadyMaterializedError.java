package com.wilton.playground.league.casual.controller.dto.error;

import java.time.LocalDate;

public record OccurrenceAlreadyMaterializedError(String message, Long seriesId, LocalDate occurrenceDate) {}
