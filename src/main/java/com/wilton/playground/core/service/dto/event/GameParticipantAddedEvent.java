package com.wilton.playground.core.service.dto.event;

import com.wilton.playground.common.core.ParticipationType;
import java.time.Instant;

public record GameParticipantAddedEvent(
        Long gameId, Instant occurredAt, Long participantId, ParticipationType participationType)
        implements GameSubscriptionEvent {}
