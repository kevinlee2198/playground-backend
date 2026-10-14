package com.wilton.playground.league.casual.event;

import java.time.LocalDate;

/**
 * Emitted when a waitlisted RSVP is promoted to YES (requirements §8 #14, consumed by PR 11's
 * notification fan-out). {@code gameId} is the materialized game when the promotion happened after
 * materialization (a withdrawal or departure backfill), null otherwise.
 */
public record WaitlistPromotedEvent(Long seriesId, LocalDate localOccurrenceDate, Long userId, Long gameId) {}
