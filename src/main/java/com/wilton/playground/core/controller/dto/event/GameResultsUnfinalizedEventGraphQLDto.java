package com.wilton.playground.core.controller.dto.event;

import java.time.Instant;

public record GameResultsUnfinalizedEventGraphQLDto(Long gameId, Instant occurredAt)
        implements GameSubscriptionEventGraphQLDto {}
