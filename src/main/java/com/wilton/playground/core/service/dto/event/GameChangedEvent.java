package com.wilton.playground.core.service.dto.event;

import java.time.Instant;

public record GameChangedEvent(Long gameId, Instant occurredAt) implements GameSubscriptionEvent {}
