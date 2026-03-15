package com.wilton.playground.core.service.dto.event;

import java.time.Instant;

public record GameEndedEvent(Long gameId, Instant occurredAt) implements GameSubscriptionEvent {}
