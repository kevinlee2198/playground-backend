package com.wilton.playground.league.ical.service.dto;

import java.time.Instant;

/**
 * One {@code VEVENT}.
 *
 * @param uid stable across refreshes, so calendar clients update the event instead of duplicating it
 * @param location null to omit
 * @param cancelled emitted as {@code STATUS:CANCELLED}; the summary already carries the prefix
 */
public record IcalEvent(
        String uid,
        Instant start,
        Instant end,
        String summary,
        String description,
        String location,
        String url,
        boolean cancelled) {}
