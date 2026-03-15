package com.wilton.playground.core.service.dto.event;

import java.time.Instant;

public record GameResultsUnfinalizedEvent(Long gameId, Instant occurredAt) implements GameSubscriptionEvent {}
