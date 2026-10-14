package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.league.casual.domain.RsvpStatus;
import java.time.LocalDate;

/** {@code defaultStatus} binds the schema's {@code RsvpAnswer} (YES/NO/MAYBE) onto the domain enum. */
public record UpsertStandingRsvpInputGraphQLDto(Long seriesId, RsvpStatus defaultStatus, LocalDate startsFromDate) {}
