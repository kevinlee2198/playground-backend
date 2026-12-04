package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.league.casual.domain.RsvpStatus;
import java.time.LocalDate;

public record UpsertStandingRsvpInputGraphQLDto(Long seriesId, RsvpStatus defaultStatus, LocalDate startsFromDate) {}
