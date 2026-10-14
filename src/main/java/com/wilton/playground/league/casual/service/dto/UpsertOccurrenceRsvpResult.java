package com.wilton.playground.league.casual.service.dto;

import com.wilton.playground.league.casual.domain.OccurrenceRsvp;

/** @param wasWaitlisted the caller asked for YES and the row is (still) WAITLIST */
public record UpsertOccurrenceRsvpResult(OccurrenceRsvp rsvp, boolean wasWaitlisted) {}
