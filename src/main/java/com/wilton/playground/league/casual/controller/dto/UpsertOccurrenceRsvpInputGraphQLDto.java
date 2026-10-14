package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.league.casual.domain.RsvpStatus;
import java.time.LocalDate;

/** {@code answer} binds the schema's {@code RsvpAnswer} (YES/NO/MAYBE) onto the domain enum. */
public record UpsertOccurrenceRsvpInputGraphQLDto(
        Long seriesId, LocalDate occurrenceDate, RsvpStatus answer, String guestName) {}
