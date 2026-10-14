package com.wilton.playground.league.casual.controller.dto;

import java.time.LocalDate;

public record OccurrenceRsvpTargetInputGraphQLDto(Long seriesId, LocalDate occurrenceDate) {}
