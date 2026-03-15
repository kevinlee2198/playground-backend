package com.wilton.playground.core.controller.dto.event;

import java.time.Instant;

public record GameEndedEventGraphQLDto(Long gameId, Instant occurredAt) implements GameSubscriptionEventGraphQLDto {}
