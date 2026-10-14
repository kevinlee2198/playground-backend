package com.wilton.playground.league.casual.controller.dto.error;

import java.time.LocalDate;

public record OccurrenceRsvpNotFoundError(String message, Long seriesId, LocalDate occurrenceDate) {}
