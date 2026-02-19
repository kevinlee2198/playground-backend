package com.wilton.playground.core.service.dto;

import java.time.Instant;

/**
 * Lightweight projection from the friends activity feed native query.
 * Contains only the fields needed for keyset pagination cursor.
 */
public record FeedGameResult(Long id, Instant startDate) {}
