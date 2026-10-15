package com.wilton.playground.league.casual.service.dto;

import com.wilton.playground.league.casual.domain.RsvpStatus;
import java.time.LocalDate;

/**
 * @param answer YES, NO or MAYBE — WAITLIST is an outcome, never a request
 * @param guestName optional "+1" name; only allowed with a YES answer; replaces any stored name
 */
public record UpsertOccurrenceRsvpRequest(
        Long seriesId, LocalDate occurrenceDate, RsvpStatus answer, String guestName) {}
