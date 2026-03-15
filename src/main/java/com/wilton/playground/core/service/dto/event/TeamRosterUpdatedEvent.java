package com.wilton.playground.core.service.dto.event;

import java.time.Instant;

public record TeamRosterUpdatedEvent(Long gameId, Instant occurredAt, Long teamInstanceId)
        implements GameSubscriptionEvent {}
