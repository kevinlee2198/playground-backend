package com.wilton.playground.core.service.dto.event;

import com.wilton.playground.core.domain.ParticipationType;
import java.time.Instant;

public record GameScoreUpdatedEvent(
        Long gameId, Instant occurredAt, Long participantId, ParticipationType participationType)
        implements GameSubscriptionEvent {}
