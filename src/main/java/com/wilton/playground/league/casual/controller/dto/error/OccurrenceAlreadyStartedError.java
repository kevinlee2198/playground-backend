package com.wilton.playground.league.casual.controller.dto.error;

import java.time.Instant;
import java.time.LocalDate;

public record OccurrenceAlreadyStartedError(
        String message, Long seriesId, LocalDate occurrenceDate, Instant startInstant) {}
