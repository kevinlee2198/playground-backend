package com.wilton.playground.core.service.dto.event;

import java.time.Instant;

public record GameResultsFinalizedEvent(Long gameId, Instant occurredAt) implements GameSubscriptionEvent {}
