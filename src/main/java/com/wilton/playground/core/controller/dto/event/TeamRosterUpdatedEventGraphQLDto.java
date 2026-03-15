package com.wilton.playground.core.controller.dto.event;

import java.time.Instant;

public record TeamRosterUpdatedEventGraphQLDto(Long gameId, Instant occurredAt, Long teamInstanceId)
        implements GameSubscriptionEventGraphQLDto {}
