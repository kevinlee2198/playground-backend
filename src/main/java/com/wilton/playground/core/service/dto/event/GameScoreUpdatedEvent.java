package com.wilton.playground.core.service.dto.event;

import java.time.Instant;

public record GameScoreUpdatedEvent(Long gameId, Instant occurredAt) implements GameSubscriptionEvent {}
