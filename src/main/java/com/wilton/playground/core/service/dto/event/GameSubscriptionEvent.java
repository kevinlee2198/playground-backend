package com.wilton.playground.core.service.dto.event;

import java.time.Instant;

public sealed interface GameSubscriptionEvent
        permits GameSubscriptionStartedEvent, GameChangedEvent, GameStatsChangedEvent {
    Long gameId();

    Instant occurredAt();
}
