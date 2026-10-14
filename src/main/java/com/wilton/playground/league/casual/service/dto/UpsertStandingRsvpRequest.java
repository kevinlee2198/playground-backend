package com.wilton.playground.league.casual.service.dto;

import com.wilton.playground.league.casual.domain.RsvpStatus;
import java.time.LocalDate;

/**
 * @param defaultStatus YES, NO or MAYBE — applied to every upcoming occurrence the member has not answered
 * @param startsFromDate first occurrence date the standing applies to; null means immediately
 */
public record UpsertStandingRsvpRequest(Long seriesId, RsvpStatus defaultStatus, LocalDate startsFromDate) {}
