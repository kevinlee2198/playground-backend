package com.wilton.playground.core.service.dto.event;

import java.time.Instant;
import java.util.List;

public record BasketballStatsSavedEvent(Long gameId, Instant occurredAt, List<Long> statisticIds)
        implements GameSubscriptionEvent {}
