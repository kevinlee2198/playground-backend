package com.wilton.playground.core.controller.dto.event;

import java.time.Instant;
import java.util.List;

public record BasketballStatsSavedEventGraphQLDto(Long gameId, Instant occurredAt, List<Long> statisticIds)
        implements GameSubscriptionEventGraphQLDto {}
