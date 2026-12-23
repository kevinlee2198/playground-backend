package com.wilton.playground.core.service.dto.event;

import java.time.Instant;

public record GameUpdatedEvent(Long gameId, Instant occurredAt) implements GameSubscriptionEvent {}
