package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.league.casual.domain.RsvpStatus;
import java.time.LocalDate;

public record UpsertOccurrenceRsvpInputGraphQLDto(
        Long seriesId, LocalDate occurrenceDate, RsvpStatus answer, String guestName) {}
