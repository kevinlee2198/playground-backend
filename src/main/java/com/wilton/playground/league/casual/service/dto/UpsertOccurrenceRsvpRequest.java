package com.wilton.playground.league.casual.service.dto;

import com.wilton.playground.league.casual.domain.RsvpStatus;
import java.time.LocalDate;

public record UpsertOccurrenceRsvpRequest(
        Long seriesId, LocalDate occurrenceDate, RsvpStatus answer, String guestName) {}
