package com.wilton.playground.league.casual.service.dto;

import com.wilton.playground.league.casual.domain.OccurrenceRsvp;

/** @param promotedUserId the first party promoted off the waitlist by this withdrawal, or null */
public record WithdrawalResult(OccurrenceRsvp rsvp, Long promotedUserId) {}
