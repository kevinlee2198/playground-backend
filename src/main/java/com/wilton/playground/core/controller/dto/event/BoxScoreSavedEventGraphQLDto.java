package com.wilton.playground.core.controller.dto.event;

import java.time.Instant;
import java.util.List;

public record BoxScoreSavedEventGraphQLDto(Long gameId, Instant occurredAt, List<Long> boxScoreIds)
        implements GameSubscriptionEventGraphQLDto {}
