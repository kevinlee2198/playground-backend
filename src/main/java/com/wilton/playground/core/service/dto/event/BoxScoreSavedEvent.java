package com.wilton.playground.core.service.dto.event;

import java.time.Instant;
import java.util.List;

public record BoxScoreSavedEvent(Long gameId, Instant occurredAt, List<Long> boxScoreIds)
        implements GameSubscriptionEvent {}
