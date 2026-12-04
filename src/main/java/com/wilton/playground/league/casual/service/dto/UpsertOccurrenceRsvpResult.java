package com.wilton.playground.league.casual.service.dto;

import com.wilton.playground.league.casual.domain.OccurrenceRsvp;

public record UpsertOccurrenceRsvpResult(OccurrenceRsvp rsvp, boolean wasWaitlisted) {}
