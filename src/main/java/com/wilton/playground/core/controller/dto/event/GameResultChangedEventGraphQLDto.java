package com.wilton.playground.core.controller.dto.event;

import java.time.Instant;

public record GameResultChangedEventGraphQLDto(Long gameId, Instant occurredAt)
        implements GameSubscriptionEventGraphQLDto {}
